using System.Globalization;
using System.Text.RegularExpressions;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.DTOs.Places;
using TravelMate.Api.Entities;
using TravelMate.Api.Helpers;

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

    public static Input ValidateFields(
        AdminPlaceFields request,
        IConfiguration configuration,
        string adminUid,
        Place? existingPlace = null)
    {
        var name = RequiredText(request.Name, 200, "Tên địa điểm");
        var description = RequiredText(request.Description, 2000, "Mô tả địa điểm", allowNewlines: true);
        var regionName = RequiredText(request.RegionName, 150, "Tên khu vực");

        var category = AdminCategoryValidation.Code(request.Category);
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

        var (imageUrl, imageSourceUrl, imageCredit, imageLicense) =
            ValidateImageFields(request, configuration, adminUid, existingPlace);

        return new Input(name, description, category, request.RegionId, regionName, request.CountryCode,
            latitude, longitude, sourceUrl, verifiedOn, imageUrl, imageSourceUrl, imageCredit, imageLicense,
            OptionalVisitText(request.SuggestedVisitTime, Place.SuggestedVisitTimeMaxLength, "Thời điểm tham quan gợi ý"),
            OptionalVisitText(request.SuggestedDuration, Place.SuggestedDurationMaxLength, "Thời lượng tham quan gợi ý"));
    }

    private static (string? ImageUrl, string? ImageSourceUrl, string? ImageCredit, string? ImageLicense) ValidateImageFields(
        AdminPlaceFields request,
        IConfiguration configuration,
        string adminUid,
        Place? existingPlace)
    {
        var rawImageUrl = TrimOrNull(request.ImageUrl);
        var rawImageSourceUrl = TrimOrNull(request.ImageSourceUrl);
        var rawImageCredit = TrimOrNull(request.ImageCredit);
        var rawImageLicense = TrimOrNull(request.ImageLicense);

        var hasAnyAttribution = rawImageSourceUrl is not null || rawImageCredit is not null || rawImageLicense is not null;
        if (rawImageUrl is null)
        {
            if (hasAnyAttribution)
                throw Invalid("Không thể cung cấp thông tin ghi công ảnh khi chưa có ảnh địa điểm.");
            return (null, null, null, null);
        }

        var existingImageUrl = TrimOrNull(existingPlace?.ImageUrl);
        var isUnchangedImage = existingImageUrl is not null
            && string.Equals(rawImageUrl, existingImageUrl, StringComparison.Ordinal);

        if (isUnchangedImage)
        {
            var existingSourceUrl = TrimOrNull(existingPlace!.ImageSourceUrl);
            var existingCredit = TrimOrNull(existingPlace.ImageCredit);
            var existingLicense = TrimOrNull(existingPlace.ImageLicense);

            if (string.Equals(rawImageSourceUrl, existingSourceUrl, StringComparison.Ordinal)
                && string.Equals(rawImageCredit, existingCredit, StringComparison.Ordinal)
                && string.Equals(rawImageLicense, existingLicense, StringComparison.Ordinal))
            {
                return (existingPlace.ImageUrl, existingPlace.ImageSourceUrl, existingPlace.ImageCredit, existingPlace.ImageLicense);
            }

            if (!hasAnyAttribution)
            {
                var hadExistingAttribution = existingSourceUrl is not null || existingCredit is not null || existingLicense is not null;
                var isOwnedPlacePhoto = CloudinaryAssetHelper.TryGetOwnedPublicId(
                    existingImageUrl, configuration, adminUid, CloudinaryAssetHelper.PlacesFolder) is not null;
                if (hadExistingAttribution && !isOwnedPlacePhoto)
                    throw Invalid("Không thể xóa thông tin ghi công của ảnh nguồn ngoài hiện có.");
                return (existingImageUrl, null, null, null);
            }

            return (
                existingImageUrl,
                HttpsUrl(rawImageSourceUrl, "URL nguồn ảnh"),
                RequiredText(rawImageCredit, 200, "Tác giả/nguồn ghi công ảnh"),
                RequiredText(rawImageLicense, 120, "Giấy phép ảnh"));
        }

        if (rawImageUrl.Length > 500
            || CloudinaryAssetHelper.TryGetOwnedPublicId(rawImageUrl, configuration, adminUid, CloudinaryAssetHelper.PlacesFolder) is null)
        {
            throw Invalid("Ảnh địa điểm phải được tải lên qua hệ thống quản trị (Cloudinary) thuộc tài khoản hiện tại.");
        }

        if (!hasAnyAttribution)
            return (rawImageUrl, null, null, null);

        return (
            rawImageUrl,
            HttpsUrl(rawImageSourceUrl, "URL nguồn ảnh"),
            RequiredText(rawImageCredit, 200, "Tác giả/nguồn ghi công ảnh"),
            RequiredText(rawImageLicense, 120, "Giấy phép ảnh"));
    }

    internal static PlaceReferenceBudgetResponse? ValidateBudget(AdminPlaceReferenceBudgetInput? budget)
    {
        if (budget is null) return null;
        if (budget.MinVndPerPerson is not int min || budget.MaxVndPerPerson is not int max ||
            min < 0 || max < min || max > PlaceReferenceBudget.MaxAmount)
            throw Invalid("Ngân sách cần hai số nguyên VND/người từ 0 đến 100.000.000; mức tối đa không được nhỏ hơn mức tối thiểu.");
        return new(min, max, RequiredText(budget.Includes, PlaceReferenceBudget.IncludesMaxLength, "Các khoản đã tính"));
    }

    private static string? OptionalVisitText(string? value, int maxLength, string label)
    {
        if (value is null) return null;
        // Check the raw value: Trim would otherwise hide leading/trailing control characters.
        if (value.Any(c => char.IsControl(c) || c is '\u2028' or '\u2029'))
            throw Invalid($"{label} phải nằm trên một dòng và không chứa ký tự điều khiển.");
        var trimmed = value.Trim();
        if (trimmed.Length == 0 || trimmed.Length > maxLength)
            throw Invalid($"{label} phải có từ 1 đến {maxLength} ký tự.");
        return trimmed;
    }

    private static string? TrimOrNull(string? value) =>
        string.IsNullOrWhiteSpace(value) ? null : value.Trim();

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
        string? ImageUrl, string? ImageSourceUrl, string? ImageCredit, string? ImageLicense,
        string? SuggestedVisitTime, string? SuggestedDuration);
}
