using System.Globalization;
using System.Text.RegularExpressions;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Admin;

namespace TravelMate.Api.Validation;

internal static partial class AdminPlaceRequestValidator
{
    private static readonly DateOnly MinVerifiedOn = new(2000, 1, 1);

    [GeneratedRegex(@"\A[a-z0-9][a-z0-9_-]{1,119}\z", RegexOptions.CultureInvariant)]
    private static partial Regex PlaceIdPattern();

    [GeneratedRegex(@"\A[a-z0-9][a-z0-9_-]{0,99}\z", RegexOptions.CultureInvariant)]
    private static partial Regex RegionIdPattern();

    [GeneratedRegex(@"\A[A-Z]{2}\z", RegexOptions.CultureInvariant)]
    private static partial Regex CountryCodePattern();

    public static string GetCreateId(string? id)
    {
        if (string.IsNullOrWhiteSpace(id))
            return $"place_{Guid.NewGuid():N}";
        if (!PlaceIdPattern().IsMatch(id))
            throw Invalid("Mã địa điểm phải dài 2-120 ký tự, bắt đầu bằng chữ thường hoặc số và chỉ gồm a-z, 0-9, _ hoặc -.");
        return id;
    }

    public static Input ValidateFields(AdminPlaceFields request)
    {
        var name = RequiredText(request.Name, 200, "Tên địa điểm");
        var description = RequiredText(request.Description, 2000, "Mô tả địa điểm", allowNewlines: true);
        var regionName = RequiredText(request.RegionName, 150, "Tên khu vực");

        if (request.Category is not ("beach" or "nature" or "food" or "culture"))
            throw Invalid("Danh mục chỉ chấp nhận beach, nature, food hoặc culture.");
        if (request.RegionId is null || !RegionIdPattern().IsMatch(request.RegionId))
            throw Invalid("Mã khu vực phải dài 1-100 ký tự, bắt đầu bằng chữ thường hoặc số và chỉ gồm a-z, 0-9, _ hoặc -.");
        if (request.CountryCode is null || !CountryCodePattern().IsMatch(request.CountryCode))
            throw Invalid("Mã quốc gia phải gồm đúng 2 chữ cái ASCII viết hoa.");

        if (request.Latitude is not double latitude || request.Longitude is not double longitude ||
            !double.IsFinite(latitude) || !double.IsFinite(longitude) ||
            latitude is < -90 or > 90 || longitude is < -180 or > 180 || (latitude == 0 && longitude == 0))
            throw Invalid("Tọa độ địa điểm không hợp lệ.");

        var sourceUrl = HttpsUrl(request.SourceUrl, "URL nguồn");
        var today = DateOnly.FromDateTime(DateTime.UtcNow);
        if (!DateOnly.TryParseExact(request.VerifiedOn, "yyyy-MM-dd", CultureInfo.InvariantCulture,
                DateTimeStyles.None, out var verifiedOn) || verifiedOn < MinVerifiedOn || verifiedOn > today)
            throw Invalid("Ngày xác minh phải đúng định dạng yyyy-MM-dd và nằm trong khoảng từ 2000-01-01 đến hôm nay (UTC).");

        string? imageUrl = null, imageSourceUrl = null, imageCredit = null, imageLicense = null;
        if (!string.IsNullOrWhiteSpace(request.ImageUrl) || !string.IsNullOrWhiteSpace(request.ImageSourceUrl) ||
            !string.IsNullOrWhiteSpace(request.ImageCredit) || !string.IsNullOrWhiteSpace(request.ImageLicense))
        {
            imageUrl = HttpsUrl(request.ImageUrl, "URL ảnh");
            imageSourceUrl = HttpsUrl(request.ImageSourceUrl, "URL nguồn ảnh");
            imageCredit = RequiredText(request.ImageCredit, 200, "Tác giả/nguồn ghi công ảnh");
            imageLicense = RequiredText(request.ImageLicense, 120, "Giấy phép ảnh");
        }

        return new Input(name, description, request.Category, request.RegionId, regionName, request.CountryCode,
            latitude, longitude, sourceUrl, verifiedOn, imageUrl, imageSourceUrl, imageCredit, imageLicense);
    }

    private static string RequiredText(string? value, int maxLength, string label, bool allowNewlines = false)
    {
        var trimmed = value?.Trim();
        if (string.IsNullOrEmpty(trimmed) || trimmed.Length > maxLength)
            throw Invalid($"{label} phải có từ 1 đến {maxLength} ký tự.");
        if (trimmed.Any(ch => char.IsControl(ch) && !(allowNewlines && ch is '\r' or '\n' or '\t')))
            throw Invalid($"{label} chứa ký tự không hợp lệ.");
        return trimmed;
    }

    private static string HttpsUrl(string? value, string label)
    {
        if (value is null || value.Length > 500 || !Uri.TryCreate(value, UriKind.Absolute, out var uri) ||
            !uri.IsWellFormedOriginalString() || !TripRequestValidator.IsValidPublicHttpsUrl(value))
            throw Invalid($"{label} phải là URL HTTPS công khai hợp lệ và tối đa 500 ký tự.");

        // Keep the scheme canonical so this place passes the planner's SQL eligibility check.
        return Uri.UriSchemeHttps + value[uri.Scheme.Length..];
    }

    internal static AppServiceException Invalid(string message) =>
        new(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", message);

    internal sealed record Input(string Name, string Description, string Category, string RegionId, string RegionName,
        string CountryCode, double Latitude, double Longitude, string SourceUrl, DateOnly VerifiedOn,
        string? ImageUrl, string? ImageSourceUrl, string? ImageCredit, string? ImageLicense);
}
