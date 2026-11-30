using System.Net;
using System.Text.Json;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Weather;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Gọi các đường dẫn OpenWeather cố định và chỉ trả về các trường thời tiết ứng dụng sử dụng.</summary>
public sealed class OpenWeatherClient(
    HttpClient httpClient,
    IConfiguration configuration,
    ILogger<OpenWeatherClient> logger,
    OpenWeatherClientOptions options) : IOpenWeatherClient
{
    public const string BaseAddress = "https://api.openweathermap.org/data/2.5/";
    public const int MaxResponseBytes = 1_000_000;

    public Task<CurrentWeatherResponse> GetCurrentAsync(
        double latitude, double longitude, CancellationToken cancellationToken = default) =>
        FetchAsync("weather", latitude, longitude, ReadCurrent, cancellationToken);

    public Task<ForecastWeatherResponse> GetForecastAsync(
        double latitude, double longitude, CancellationToken cancellationToken = default) =>
        FetchAsync("forecast", latitude, longitude, ReadForecast, cancellationToken);

    private async Task<T> FetchAsync<T>(
        string endpoint, double latitude, double longitude, Func<JsonElement, string, T> parse,
        CancellationToken cancellationToken)
    {
        var apiKey = configuration["OpenWeather:ApiKey"]?.Trim();
        if (string.IsNullOrEmpty(apiKey))
            throw new AppServiceException(StatusCodes.Status503ServiceUnavailable, "Không có dữ liệu thời tiết",
                "Dịch vụ thời tiết chưa được cấu hình trên máy chủ.");

        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        deadline.CancelAfter(options.Timeout);
        try
        {
            var address = FormattableString.Invariant(
                $"{endpoint}?lat={latitude:R}&lon={longitude:R}&units=metric&lang=vi&appid={Uri.EscapeDataString(apiKey)}");
            using var request = new HttpRequestMessage(HttpMethod.Get, address);
            request.Headers.Accept.ParseAdd("application/json");
            using var response = await httpClient.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, deadline.Token);
            if (!response.IsSuccessStatusCode)
            {
                logger.LogWarning("OpenWeather {Endpoint} trả về HTTP {StatusCode}.", endpoint, (int)response.StatusCode);
                if (response.StatusCode == HttpStatusCode.TooManyRequests)
                    throw new AppServiceException(StatusCodes.Status503ServiceUnavailable, "Dịch vụ thời tiết quá tải",
                        "Vui lòng thử lại sau.");
                throw BadGateway();
            }

            using var json = await ReadJsonAsync(response.Content, deadline.Token);
            var root = json.RootElement;
            if (root.ValueKind != JsonValueKind.Object ||
                (root.TryGetProperty("cod", out var code) && code.ToString() != "200"))
                throw new JsonException();
            return parse(root, apiKey);
        }
        catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
        {
            // Propagate cancellation, not the original (potentially secret-bearing) exception.
            throw new OperationCanceledException(cancellationToken);
        }
        catch (OperationCanceledException)
        {
            logger.LogWarning("Yêu cầu OpenWeather {Endpoint} hết thời gian chờ.", endpoint);
            throw new AppServiceException(StatusCodes.Status504GatewayTimeout, "Hết thời gian chờ",
                "Dịch vụ thời tiết phản hồi quá chậm. Vui lòng thử lại sau.");
        }
        catch (HttpRequestException ex) when (ex.InnerException is TimeoutException)
        {
            logger.LogWarning("Kết nối OpenWeather {Endpoint} hết thời gian chờ.", endpoint);
            throw new AppServiceException(StatusCodes.Status504GatewayTimeout, "Hết thời gian chờ",
                "Dịch vụ thời tiết phản hồi quá chậm. Vui lòng thử lại sau.");
        }
        catch (Exception ex) when (ex is HttpRequestException or IOException or JsonException or InvalidOperationException or ArgumentException)
        {
            // Network and parsing exceptions can include the full URI, upstream headers or body.
            logger.LogWarning("Không đọc được dữ liệu OpenWeather {Endpoint}.", endpoint);
            throw BadGateway();
        }
    }

    private static async Task<JsonDocument> ReadJsonAsync(HttpContent content, CancellationToken token)
    {
        if (content.Headers.ContentLength > MaxResponseBytes)
            throw new JsonException();

        await using var stream = await content.ReadAsStreamAsync(token);
        using var buffer = new MemoryStream();
        var chunk = new byte[8192];
        while (true)
        {
            var count = await stream.ReadAsync(chunk.AsMemory(), token);
            if (count == 0)
                break;
            if (buffer.Length + count > MaxResponseBytes)
                throw new JsonException();
            buffer.Write(chunk, 0, count);
        }
        buffer.Position = 0;
        return await JsonDocument.ParseAsync(buffer, cancellationToken: token);
    }

    private static CurrentWeatherResponse ReadCurrent(JsonElement root, string apiKey)
    {
        var main = Property(root, "main");
        return new(200, Epoch(root) ?? throw new JsonException(), Timezone(root),
            new CurrentWeatherMainDto(Number(main, "temp"), Number(main, "feels_like"), Number(main, "humidity")),
            Wind(root), Conditions(root, apiKey));
    }

    private static ForecastWeatherResponse ReadForecast(JsonElement root, string apiKey)
    {
        var timezone = Timezone(Property(root, "city"));
        var list = Property(root, "list");
        if (list.ValueKind != JsonValueKind.Array)
            throw new JsonException();
        var slots = new List<ForecastSlotDto>();
        foreach (var item in list.EnumerateArray().Take(40))
        {
            if (Epoch(item) is not { } epoch)
                continue;
            slots.Add(new(epoch, new ForecastMainDto(Number(Property(item, "main"), "temp")),
                Number(item, "pop"), Wind(item), Conditions(item, apiKey)));
        }
        if (slots.Count == 0)
            throw new JsonException();
        return new("200", new ForecastCityDto(timezone), slots);
    }

    private static WeatherWindDto Wind(JsonElement parent) => new(Number(Property(parent, "wind"), "speed"));

    private static WeatherConditionDto[] Conditions(JsonElement parent, string apiKey)
    {
        var weather = Property(parent, "weather");
        if (weather.ValueKind != JsonValueKind.Array || weather.GetArrayLength() == 0)
            return [];
        var first = weather[0];
        var id = Integer(first, "id");
        return [new(id is >= 1 and <= 999 and var condId ? (int)condId : null,
            SafeText(first, "description", 120, apiKey), SafeText(first, "icon", 3, apiKey))];
    }

    private static string SafeText(JsonElement parent, string name, int maxLength, string apiKey)
    {
        var value = Property(parent, name);
        return value.ValueKind == JsonValueKind.String && value.GetString() is { } text &&
            text.Length <= maxLength && !text.Contains(apiKey, StringComparison.OrdinalIgnoreCase) ? text : "";
    }

    private static long? Epoch(JsonElement obj) =>
        Integer(obj, "dt") is >= 1 and <= 253_402_214_400L and var epoch ? epoch : null;

    private static int Timezone(JsonElement obj) =>
        Integer(obj, "timezone") is >= -64_800 and <= 64_800 and var timezone ? (int)timezone : throw new JsonException();

    private static JsonElement Property(JsonElement obj, string name) =>
        obj.ValueKind == JsonValueKind.Object && obj.TryGetProperty(name, out var prop) ? prop : default;

    private static double? Number(JsonElement obj, string name) =>
        Property(obj, name) is { ValueKind: JsonValueKind.Number } prop &&
        prop.TryGetDouble(out var number) && double.IsFinite(number) ? number : null;

    private static long? Integer(JsonElement obj, string name) =>
        Property(obj, name) is { ValueKind: JsonValueKind.Number } prop && prop.TryGetInt64(out var number) ? number : null;

    private static AppServiceException BadGateway() => new(StatusCodes.Status502BadGateway,
        "Lỗi dịch vụ thời tiết", "Không tải được dữ liệu thời tiết từ nhà cung cấp.");
}

public sealed class OpenWeatherClientOptions
{
    public TimeSpan Timeout { get; init; } = TimeSpan.FromSeconds(8);
}
