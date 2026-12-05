using System.Net;
using System.Net.Http.Json;
using System.Text;
using System.Text.Json;
using Microsoft.Extensions.Configuration;
using TravelMate.Api.Common;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Tests;

/// <summary>Provider-boundary failures remain sanitized even though PlannerService can fall back to the catalog.</summary>
public sealed class GeminiClientTests
{
    private const string FakeKey = "synthetic-gemini-client-key-only";
    private const string PrivateDetail = "synthetic-private-provider-detail";
    private static readonly PlannerPreferences Preferences = new(2, 2, 3_500_000L, "balanced", ["beach", "food"]);
    private static readonly PlannerCandidate[] Candidates =
    [
        new("dn-my-khe", "Bãi biển Mỹ Khê", "beach"),
        new("dn-cho-han", "Chợ Hàn", "food")
    ];

    [Theory]
    [InlineData(HttpStatusCode.InternalServerError, 502)]
    [InlineData(HttpStatusCode.BadRequest, 502)]
    [InlineData(HttpStatusCode.TooManyRequests, 503)]
    [InlineData(HttpStatusCode.ServiceUnavailable, 503)]
    [InlineData(HttpStatusCode.RequestTimeout, 504)]
    [InlineData(HttpStatusCode.GatewayTimeout, 504)]
    public async Task ProviderStatus_IsMappedWithoutExposingProviderBodyOrKey(HttpStatusCode status, int expected)
    {
        using var http = StubHttpClient(_ => Task.FromResult(JsonResponse(status,
            JsonSerializer.Serialize(new { error = new { message = $"{PrivateDetail}: {FakeKey}" } }))));

        await AssertSanitizedFailureAsync(CreateClient(http), expected);
    }

    [Theory]
    [InlineData("not-json", false)]
    [InlineData("""{"candidates":[]}""", false)]
    [InlineData("""{"candidates":[{"finishReason":"STOP","content":{"parts":[{}]}}]}""", false)]
    [InlineData("not-an-itinerary", true)]
    [InlineData("""{"stops":[]}""", true)]
    [InlineData("""[{"day":0,"time":"09:00","placeId":"dn-my-khe"}]""", true)]
    public async Task MalformedEnvelopeOrProposal_IsSanitized502(string payload, bool wrapAsText)
    {
        using var http = StubHttpClient(_ => Task.FromResult(wrapAsText
            ? GeminiResponse(payload) : JsonResponse(HttpStatusCode.OK, payload)));

        await AssertSanitizedFailureAsync(CreateClient(http), 502);
    }

    [Theory]
    [InlineData("")]
    [InlineData("   ")]
    [InlineData("key\nwith-control-character")]
    public async Task InvalidApiKey_IsSanitized503WithoutSendingRequest(string key)
    {
        var requests = 0;
        using var http = StubHttpClient(_ =>
        {
            requests++;
            throw new InvalidOperationException("Configuration errors must fail before transport.");
        });

        var exception = await AssertSanitizedFailureAsync(CreateClient(http, key: key), 503);
        if (!string.IsNullOrWhiteSpace(key))
        {
            Assert.DoesNotContain(key, exception.ToString());
            Assert.DoesNotContain(key, exception.Title);
            Assert.DoesNotContain(key.Replace("\n", "\\n"), exception.ToString());
            Assert.DoesNotContain(key.Replace("\n", "\\n"), exception.Title);
        }
        Assert.Equal(0, requests);
    }

    [Theory]
    [InlineData(HttpRequestError.NameResolutionError)]
    [InlineData(HttpRequestError.ConnectionError)]
    [InlineData(HttpRequestError.SecureConnectionError)]
    public async Task ConnectionFailure_IsSanitized503(HttpRequestError error)
    {
        using var http = StubHttpClient(_ => throw new HttpRequestException(error, $"{PrivateDetail}: {FakeKey}"));

        await AssertSanitizedFailureAsync(CreateClient(http), 503);
    }

    [Fact]
    public async Task TransportTimeout_IsSanitized504()
    {
        using var http = StubHttpClient(_ => throw new HttpRequestException(PrivateDetail, new TimeoutException(FakeKey)));

        await AssertSanitizedFailureAsync(CreateClient(http), 504);
    }

    [Fact]
    public async Task CallerCancellation_PropagatesCallerTokenAndCancelsOutboundRequest()
    {
        using var caller = new CancellationTokenSource();
        var outboundCanceled = false;
        using var http = StubHttpClient(async token =>
        {
            caller.Cancel();
            try
            {
                await Task.Delay(Timeout.InfiniteTimeSpan, token);
            }
            finally
            {
                outboundCanceled = token.IsCancellationRequested;
            }
            throw new InvalidOperationException("The caller must cancel the simulated transport.");
        });

        var exception = await Assert.ThrowsAnyAsync<OperationCanceledException>(() =>
            CreateClient(http).GenerateAsync(Preferences, Candidates, caller.Token));

        Assert.Equal(caller.Token, exception.CancellationToken);
        Assert.True(outboundCanceled);
    }

    [Fact]
    public async Task ProviderDeadline_IsSanitized504AndCancelsOutboundRequest()
    {
        var outboundCanceled = false;
        using var http = StubHttpClient(async token =>
        {
            try
            {
                await Task.Delay(Timeout.InfiniteTimeSpan, token);
            }
            finally
            {
                outboundCanceled = token.IsCancellationRequested;
            }
            throw new InvalidOperationException("The provider deadline must cancel the simulated transport.");
        });
        using var testDeadline = new CancellationTokenSource(TimeSpan.FromSeconds(5));

        await AssertSanitizedFailureAsync(CreateClient(http, timeout: TimeSpan.FromMilliseconds(100)), 504, testDeadline.Token);

        Assert.True(outboundCanceled);
        Assert.False(testDeadline.IsCancellationRequested);
    }

    [Theory]
    [InlineData("declared-oversize")]
    [InlineData("unknown-length")]
    [InlineData("false-length")]
    public async Task OversizeProviderResponse_IsBoundedAndSanitized502(string lengthMode)
    {
        var payload = Encoding.UTF8.GetBytes(new string(' ', GeminiClient.MaxResponseBytes + 512) + PrivateDetail + FakeKey);
        using var stream = new NonSeekableReadStream(payload);
        using var http = StubHttpClient(_ =>
        {
            var content = new StreamContent(stream);
            content.Headers.ContentLength = lengthMode switch
            {
                "declared-oversize" => payload.Length,
                "false-length" => 1,
                _ => null
            };
            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = content });
        });

        await AssertSanitizedFailureAsync(CreateClient(http), 502);

        Assert.Equal(lengthMode == "declared-oversize" ? 0 : GeminiClient.MaxResponseBytes + 1, stream.BytesRead);
        Assert.True(stream.WasDisposed);
    }

    private static GeminiClient CreateClient(HttpClient http, string key = FakeKey, TimeSpan? timeout = null)
    {
        // No host, appsettings, developer secrets, Firebase, database or real transport is involved.
        var configuration = new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
        {
            ["Gemini:ApiKey"] = key,
            ["Gemini:Model"] = "gemini-2.5-flash"
        }).Build();
        return new GeminiClient(http, configuration, new GeminiClientOptions { Timeout = timeout ?? TimeSpan.FromSeconds(2) });
    }

    private static async Task<AppServiceException> AssertSanitizedFailureAsync(GeminiClient client, int status, CancellationToken token = default)
    {
        var exception = await Assert.ThrowsAsync<AppServiceException>(() => client.GenerateAsync(Preferences, Candidates, token));
        Assert.Equal(status, exception.StatusCode);
        Assert.Null(exception.InnerException);
        Assert.Null(exception.Extensions);
        Assert.DoesNotContain(PrivateDetail, exception.ToString());
        Assert.DoesNotContain(FakeKey, exception.ToString());
        Assert.DoesNotContain(PrivateDetail, exception.Title);
        Assert.DoesNotContain(FakeKey, exception.Title);
        return exception;
    }

    private static HttpClient StubHttpClient(Func<CancellationToken, Task<HttpResponseMessage>> reply) =>
        new(new StubHandler(reply)) { Timeout = Timeout.InfiniteTimeSpan };

    private static HttpResponseMessage JsonResponse(HttpStatusCode status, string body) => new(status)
    {
        Content = new StringContent(body, Encoding.UTF8, "application/json")
    };

    private static HttpResponseMessage GeminiResponse(string text) => new(HttpStatusCode.OK)
    {
        Content = JsonContent.Create(new
        {
            candidates = new[] { new { finishReason = "STOP", content = new { parts = new[] { new { text } } } } }
        })
    };

    private sealed class StubHandler(Func<CancellationToken, Task<HttpResponseMessage>> reply) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Assert.Equal(HttpMethod.Post, request.Method);
            Assert.Equal("https", request.RequestUri!.Scheme);
            Assert.Equal("generativelanguage.googleapis.com", request.RequestUri.Host);
            return reply(cancellationToken);
        }
    }

    private sealed class NonSeekableReadStream(byte[] bytes) : Stream
    {
        private readonly MemoryStream _inner = new(bytes);
        public int BytesRead { get; private set; }
        public bool WasDisposed { get; private set; }
        public override bool CanRead => true;
        public override bool CanSeek => false;
        public override bool CanWrite => false;
        public override long Length => throw new NotSupportedException();
        public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }
        public override int Read(byte[] buffer, int offset, int count)
        {
            var read = _inner.Read(buffer, offset, count);
            BytesRead += read;
            return read;
        }
        public override async ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken cancellationToken = default)
        {
            var read = await _inner.ReadAsync(buffer, cancellationToken);
            BytesRead += read;
            return read;
        }
        protected override void Dispose(bool disposing)
        {
            WasDisposed = true;
            if (disposing) _inner.Dispose();
            base.Dispose(disposing);
        }
        public override void Flush() => throw new NotSupportedException();
        public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
        public override void SetLength(long value) => throw new NotSupportedException();
        public override void Write(byte[] buffer, int offset, int count) => throw new NotSupportedException();
    }
}
