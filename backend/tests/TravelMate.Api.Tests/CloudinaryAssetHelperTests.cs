using Microsoft.Extensions.Configuration;
using TravelMate.Api.Helpers;

namespace TravelMate.Api.Tests;

public sealed class CloudinaryAssetHelperTests
{
    private static IConfiguration BuildConfig(string? cloudName = "demo", string? prefix = "travelmate") =>
        new ConfigurationBuilder()
            .AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["Cloudinary:CloudName"]    = cloudName,
                ["Cloudinary:FolderPrefix"] = prefix
            })
            .Build();

    [Theory]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/trips/user1/abc123.jpg", "trips", "travelmate/trips/user1/abc123")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1732800000/travelmate/stops/user1/stop_1-a.png", "stops", "travelmate/stops/user1/stop_1-a")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v42/travelmate/avatars/user1/av.webp", "avatars", "travelmate/avatars/user1/av")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v42/travelmate/journals/user1/j1.jpeg", null, "travelmate/journals/user1/j1")]
    public void TryGetOwnedPublicId_AcceptsCanonicalOwnedUrls(string url, string? requiredFolder, string expectedPublicId)
    {
        var config = BuildConfig();
        var actual = CloudinaryAssetHelper.TryGetOwnedPublicId(url, config, "user1", requiredFolder);
        Assert.Equal(expectedPublicId, actual);
    }

    [Theory]
    [InlineData("http://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user1/av.jpg")]
    [InlineData("https://res.cloudinary.com/othercloud/image/upload/v1/travelmate/avatars/user1/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user2/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/User1/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/w_200,h_200/v1/travelmate/avatars/user1/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user1/av.jpg?foo=bar")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user1/av.jpg#frag")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user1/av.gif")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user1/../user2/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/user1/sub/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/vabc/travelmate/avatars/user1/av.jpg")]
    [InlineData("https://res.cloudinary.com/demo/raw/upload/v1/travelmate/avatars/user1/av.jpg")]
    [InlineData("https://lh3.googleusercontent.com/a/fake-avatar=s96-c")]
    public void TryGetOwnedPublicId_RejectsUntrustedOrNonOwnedUrls(string url)
    {
        var config = BuildConfig();
        Assert.Null(CloudinaryAssetHelper.TryGetOwnedPublicId(url, config, "user1"));
    }

    [Fact]
    public void TryGetOwnedPublicId_EnforcesRequiredFolder()
    {
        var config = BuildConfig();
        var tripUrl = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/trips/user1/cover.jpg";

        Assert.Null(CloudinaryAssetHelper.TryGetOwnedPublicId(tripUrl, config, "user1", requiredFolder: "avatars"));
        Assert.Equal("travelmate/trips/user1/cover", CloudinaryAssetHelper.TryGetOwnedPublicId(tripUrl, config, "user1", requiredFolder: "trips"));
    }

    [Theory]
    [InlineData("travelmate/trips/user1/img1", true)]
    [InlineData("travelmate/avatars/user1/av_1-b", true)]
    [InlineData("travelmate/TRIPS/user1/img1", false)]
    [InlineData("travelmate/trips/user2/img1", false)]
    [InlineData("travelmate/trips/user1/nested/img1", false)]
    [InlineData("travelmate/unknown/user1/img1", false)]
    [InlineData("otherroot/trips/user1/img1", false)]
    public void IsOwnedPublicId_ValidatesStrictOwnership(string publicId, bool expected)
    {
        Assert.Equal(expected, CloudinaryAssetHelper.IsOwnedPublicId(publicId, "travelmate", "user1"));
    }
}
