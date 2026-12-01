using System.Globalization;
using System.Net;
using System.Net.Sockets;
using TravelMate.Api.DTOs.Trips;

namespace TravelMate.Api.Validation;

/// <summary>Kiểm tra tính hợp lệ dữ liệu đầu vào cho chuyến đi.</summary>
public static class TripRequestValidator
{
    public const long MaxMoneyAmount = 999_999_999_999L;
    public const int MaxPeople = 20;
    public const int MaxUrlLength = 500;
    public const int MaxInterestsCount = 50;

    private const int MaxTripNameLength = 200;
    private const int MaxDestinationIdLength = 100;
    private const int MaxDestinationNameLength = 200;
    private const int MaxTravelTypeLength = 80;
    private const int MaxPaceLength = 60;
    private const int MaxInterestLength = 80;
    private const int MaxStopTitleLength = 200;
    private const int MaxStopCategoryLength = 80;
    private const int MaxStopImageNameLength = 120;
    private const int MaxStopDescriptionLength = 2000;
    private const int MaxStopPlaceIdLength = 120;
    private const int MaxExpenseTitleLength = 200;
    private const int MaxExpenseNoteLength = 1000;

    public static string? Validate(UpsertTripRequest? request)
    {
        if (request is null)
            return "Dữ liệu chuyến đi không được để trống.";

        if (string.IsNullOrWhiteSpace(request.Name))
            return "Tên chuyến đi không được để trống.";
        if (request.Name.Trim().Length > MaxTripNameLength)
            return $"Tên chuyến đi không được vượt quá {MaxTripNameLength} ký tự.";

        if (string.IsNullOrWhiteSpace(request.DestinationId) || string.IsNullOrWhiteSpace(request.DestinationName))
            return "Điểm đến không được để trống.";
        if (request.DestinationId.Trim().Length > MaxDestinationIdLength)
            return $"Mã điểm đến không được vượt quá {MaxDestinationIdLength} ký tự.";
        if (request.DestinationName.Trim().Length > MaxDestinationNameLength)
            return $"Tên điểm đến không được vượt quá {MaxDestinationNameLength} ký tự.";

        if (!TryParseIsoDate(request.StartDate, out var startDate) || !TryParseIsoDate(request.EndDate, out var endDate))
            return "Ngày bắt đầu và ngày kết thúc phải đúng định dạng yyyy-MM-dd.";
        if (endDate < startDate)
            return "Ngày kết thúc phải từ ngày bắt đầu trở đi.";

        if (!string.IsNullOrWhiteSpace(request.EndedOn))
        {
            if (!TryParseIsoDate(request.EndedOn, out var endedOn) || endedOn < startDate || endedOn > endDate)
                return "Ngày kết thúc sớm không hợp lệ.";
        }

        if (request.People is < 1 or > MaxPeople)
            return $"Số người tham gia phải từ 1 đến {MaxPeople}.";

        if (request.Budget is <= 0 or > MaxMoneyAmount)
            return $"Ngân sách phải lớn hơn 0 và không vượt quá {MaxMoneyAmount}.";

        if (string.IsNullOrWhiteSpace(request.TravelType))
            return "Hình thức đồng hành không được để trống.";
        if (request.TravelType.Trim().Length > MaxTravelTypeLength)
            return $"Hình thức đồng hành không được vượt quá {MaxTravelTypeLength} ký tự.";

        if (string.IsNullOrWhiteSpace(request.Pace))
            return "Nhịp độ chuyến đi không được để trống.";
        if (request.Pace.Trim().Length > MaxPaceLength)
            return $"Nhịp độ chuyến đi không được vượt quá {MaxPaceLength} ký tự.";

        if (request.Interests is not null)
        {
            if (request.Interests.Count > MaxInterestsCount)
                return $"Số lượng sở thích không được vượt quá {MaxInterestsCount}.";

            foreach (var interest in request.Interests)
            {
                if (string.IsNullOrWhiteSpace(interest))
                    return "Sở thích không được để trống.";
                if (interest.Trim().Length > MaxInterestLength)
                    return $"Mỗi sở thích không được vượt quá {MaxInterestLength} ký tự.";
            }
        }

        if (!string.IsNullOrWhiteSpace(request.CoverImageUrl) && !IsValidPublicHttpsUrl(request.CoverImageUrl))
            return "Đường dẫn ảnh bìa phải là URL HTTPS công khai và tối đa 500 ký tự.";

        var tripDays = endDate.DayNumber - startDate.DayNumber + 1;
        var seenStopIds = new HashSet<Guid>();

        if (request.Stops is not null)
        {
            foreach (var stop in request.Stops)
            {
                if (stop is null)
                    return "Thông tin điểm dừng không hợp lệ.";

                if (stop.Id is { } stopId && stopId != Guid.Empty && !seenStopIds.Add(stopId))
                    return "ID điểm dừng bị trùng lặp trong yêu cầu.";

                if (stop.Position < 0)
                    return "Thứ tự điểm dừng không được âm.";

                if (string.IsNullOrWhiteSpace(stop.Title))
                    return "Tên điểm dừng không được để trống.";
                if (stop.Title.Trim().Length > MaxStopTitleLength)
                    return $"Tên điểm dừng không được vượt quá {MaxStopTitleLength} ký tự.";

                if (string.IsNullOrWhiteSpace(stop.Category))
                    return "Danh mục điểm dừng không được để trống.";
                if (stop.Category.Trim().Length > MaxStopCategoryLength)
                    return $"Danh mục điểm dừng không được vượt quá {MaxStopCategoryLength} ký tự.";

                if (!string.IsNullOrWhiteSpace(stop.ImageName) && stop.ImageName.Trim().Length > MaxStopImageNameLength)
                    return $"Tên ảnh điểm dừng không được vượt quá {MaxStopImageNameLength} ký tự.";

                if (!string.IsNullOrWhiteSpace(stop.ImageUrl) && !IsValidPublicHttpsUrl(stop.ImageUrl))
                    return "Đường dẫn ảnh điểm dừng phải là URL HTTPS công khai và tối đa 500 ký tự.";

                if (stop.Cost is < 0 or > MaxMoneyAmount)
                    return $"Chi phí điểm dừng phải nằm trong khoảng từ 0 đến {MaxMoneyAmount}.";

                if (stop.Day < 0 || stop.Day >= tripDays)
                    return "Ngày của điểm dừng nằm ngoài khoảng thời gian chuyến đi.";

                if (!string.IsNullOrWhiteSpace(stop.Time) && !IsValidTime(stop.Time))
                    return "Giờ của điểm dừng phải đúng định dạng HH:mm (00:00 đến 23:59).";

                if (!string.IsNullOrWhiteSpace(stop.Description) && stop.Description.Trim().Length > MaxStopDescriptionLength)
                    return $"Mô tả điểm dừng không được vượt quá {MaxStopDescriptionLength} ký tự.";

                if (stop.LatitudeSpecified != stop.LongitudeSpecified || stop.Latitude.HasValue != stop.Longitude.HasValue)
                    return "Vĩ độ và kinh độ của điểm dừng phải được gửi theo cặp.";

                if (stop.Latitude is double lat && stop.Longitude is double lon &&
                    (!double.IsFinite(lat) || !double.IsFinite(lon) || lat is < -90 or > 90 ||
                     lon is < -180 or > 180 || (lat == 0 && lon == 0)))
                    return "Tọa độ điểm dừng không hợp lệ.";

                if (!string.IsNullOrWhiteSpace(stop.PlaceId) && stop.PlaceId.Trim().Length > MaxStopPlaceIdLength)
                    return $"Mã địa điểm không được vượt quá {MaxStopPlaceIdLength} ký tự.";
            }
        }

        var seenExpenseIds = new HashSet<Guid>();

        if (request.Expenses is not null)
        {
            foreach (var expense in request.Expenses)
            {
                if (expense is null)
                    return "Thông tin khoản chi tiêu không hợp lệ.";

                if (expense.Id is { } expenseId && expenseId != Guid.Empty && !seenExpenseIds.Add(expenseId))
                    return "ID khoản chi tiêu bị trùng lặp trong yêu cầu.";

                if (expense.Position < 0)
                    return "Thứ tự khoản chi tiêu không được âm.";

                if (string.IsNullOrWhiteSpace(expense.Title))
                    return "Tên khoản chi tiêu không được để trống.";
                if (expense.Title.Trim().Length > MaxExpenseTitleLength)
                    return $"Tên khoản chi tiêu không được vượt quá {MaxExpenseTitleLength} ký tự.";

                if (expense.Amount is < 0 or > MaxMoneyAmount)
                    return $"Số tiền chi tiêu phải nằm trong khoảng từ 0 đến {MaxMoneyAmount}.";

                if (!IsValidExpenseDate(expense.Date))
                    return "Ngày chi tiêu phải đúng định dạng yyyy-MM-dd hoặc dd/MM/yyyy.";

                if (expense.StopId is { } linkedStopId)
                {
                    if (linkedStopId == Guid.Empty || !seenStopIds.Contains(linkedStopId))
                        return "Khoản chi tiêu liên kết đến điểm dừng không tồn tại trong chuyến đi.";
                }

                if (!string.IsNullOrWhiteSpace(expense.Note) && expense.Note.Trim().Length > MaxExpenseNoteLength)
                    return $"Ghi chú khoản chi tiêu không được vượt quá {MaxExpenseNoteLength} ký tự.";
            }
        }

        return null;
    }

    private static bool TryParseIsoDate(string? value, out DateOnly date)
    {
        date = default;
        if (string.IsNullOrWhiteSpace(value))
            return false;

        var trimmed = value.Trim();
        return trimmed.Length == 10
            && DateOnly.TryParseExact(trimmed, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out date);
    }

    private static bool IsValidExpenseDate(string? value)
    {
        if (string.IsNullOrWhiteSpace(value))
            return false;

        var trimmed = value.Trim();
        return trimmed.Length == 10
            && (DateOnly.TryParseExact(trimmed, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out _)
                || DateOnly.TryParseExact(trimmed, "dd/MM/yyyy", CultureInfo.InvariantCulture, DateTimeStyles.None, out _));
    }

    private static bool IsValidTime(string value)
    {
        var trimmed = value.Trim();
        return trimmed.Length == 5
            && TimeOnly.TryParseExact(trimmed, "HH:mm", CultureInfo.InvariantCulture, DateTimeStyles.None, out _);
    }

    internal static bool IsValidPublicHttpsUrl(string value)
    {
        var trimmed = value.Trim();
        if (trimmed.Length == 0 || trimmed.Length > MaxUrlLength)
            return false;

        if (!Uri.TryCreate(trimmed, UriKind.Absolute, out var uri))
            return false;

        if (!string.Equals(uri.Scheme, Uri.UriSchemeHttps, StringComparison.OrdinalIgnoreCase))
            return false;

        if (!string.IsNullOrEmpty(uri.UserInfo) || uri.IsLoopback)
            return false;

        var host = uri.DnsSafeHost;
        if (string.IsNullOrWhiteSpace(host))
            return false;

        if (uri.HostNameType is UriHostNameType.IPv4 or UriHostNameType.IPv6)
            return IPAddress.TryParse(host, out var ip) && IsPublicIpAddress(ip);

        if (uri.HostNameType != UriHostNameType.Dns)
            return false;

        if (host.StartsWith('.') || host.EndsWith('.') || !host.Contains('.'))
            return false;

        if (host.Equals("localhost", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".localhost", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".local", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".internal", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".localdomain", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".home", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".lan", StringComparison.OrdinalIgnoreCase)
            || host.EndsWith(".arpa", StringComparison.OrdinalIgnoreCase))
        {
            return false;
        }

        return true;
    }

    private static bool IsPublicIpAddress(IPAddress ip)
    {
        if (ip.IsIPv4MappedToIPv6)
            ip = ip.MapToIPv4();

        if (IPAddress.IsLoopback(ip))
            return false;

        if (ip.AddressFamily == AddressFamily.InterNetwork)
        {
            var bytes = ip.GetAddressBytes();
            return bytes[0] switch
            {
                0 => false,
                10 => false,
                127 => false,
                100 when bytes[1] is >= 64 and <= 127 => false,
                169 when bytes[1] == 254 => false,
                172 when bytes[1] is >= 16 and <= 31 => false,
                192 when bytes[1] == 168 => false,
                192 when bytes[1] == 0 && bytes[2] == 0 => false,
                192 when bytes[1] == 0 && bytes[2] == 2 => false,
                198 when bytes[1] is 18 or 19 => false,
                198 when bytes[1] == 51 && bytes[2] == 100 => false,
                203 when bytes[1] == 0 && bytes[2] == 113 => false,
                >= 224 => false,
                _ => true
            };
        }

        if (ip.AddressFamily == AddressFamily.InterNetworkV6)
        {
            if (ip.Equals(IPAddress.IPv6Any)
                || ip.Equals(IPAddress.IPv6Loopback)
                || ip.Equals(IPAddress.IPv6None)
                || ip.IsIPv6LinkLocal
                || ip.IsIPv6SiteLocal
                || ip.IsIPv6Multicast
                || ip.IsIPv6Teredo)
            {
                return false;
            }

            var bytes = ip.GetAddressBytes();
            if ((bytes[0] & 0xFE) == 0xFC)
                return false;

            if (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0D && bytes[3] == 0xB8)
                return false;

            return true;
        }

        return false;
    }
}
