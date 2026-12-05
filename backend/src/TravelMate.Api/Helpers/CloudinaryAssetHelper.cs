namespace TravelMate.Api.Helpers;

/// <summary>Nhận diện các ảnh gốc được TravelMate tải lên và các URL tham chiếu cùng ảnh.</summary>
public static class CloudinaryAssetHelper
{
    internal const string PlacesFolder = "places";
    private const string DeliveryPrefix = "https://res.cloudinary.com/";

    public static string NormalizeFolder(string folder) =>
        IsUploadFolder(folder.ToLowerInvariant()) ? folder.ToLowerInvariant() : "trips";

    public static string GetRootFolder(IConfiguration configuration)
    {
        var prefix = configuration["Cloudinary:FolderPrefix"]?.Trim().Trim('/');
        return string.IsNullOrWhiteSpace(prefix) ? "travelmate" : prefix;
    }

    public static bool IsOwnedPublicId(string? publicId, string rootFolder, string uid, string? requiredFolder = null)
    {
        if (publicId is null || !IsSafeSegment(uid))
            return false;

        var parts = publicId.Split('/');
        return IsGeneratedPublicId(parts, rootFolder.Split('/'))
            && parts[^2] == uid
            && (requiredFolder is null || parts[^3] == requiredFolder);
    }

    public static string? TryGetOwnedPublicId(string? url, IConfiguration configuration, string uid, string? requiredFolder = null)
    {
        var cloud = configuration["Cloudinary:CloudName"]?.Trim();
        if (url?.Trim() is not { } trimmed || !IsSafeSegment(cloud))
            return null;

        var prefix = $"{DeliveryPrefix}{cloud}/image/upload/";
        if (!trimmed.StartsWith(prefix, StringComparison.Ordinal))
            return null;

        // Kiểm tra chuỗi gốc: không chấp nhận biến đổi, giải mã, query hay chuẩn hóa đường dẫn để xóa.
        var path = trimmed[prefix.Length..];
        var slash = path.IndexOf('/');
        var dot = path.LastIndexOf('.');
        if (slash < 2 || dot <= slash || path[0] != 'v' || !path[1..slash].All(char.IsAsciiDigit)
            || path[dot..] is not (".jpg" or ".jpeg" or ".png" or ".webp"))
            return null;

        var publicId = path[(slash + 1)..dot];
        return IsOwnedPublicId(publicId, GetRootFolder(configuration), uid, requiredFolder) ? publicId : null;
    }

    // Tham chiếu được nhận diện rộng hơn ứng viên xóa: phiên bản, định dạng,
    // query, hoặc biến đổi khác vẫn có thể đang sử dụng cùng publicId.
    public static string? TryGetReferencedPublicId(string? url, IConfiguration configuration)
    {
        if (url?.Trim() is not { Length: > 0 } trimmed
            || !Uri.TryCreate(trimmed, UriKind.Absolute, out var uri)
            || !string.Equals(uri.Host, "res.cloudinary.com", StringComparison.OrdinalIgnoreCase)
            || uri.Scheme is not ("http" or "https"))
            return null;

        var root = GetRootFolder(configuration).Split('/');
        var parts = Uri.UnescapeDataString(uri.AbsolutePath).TrimStart('/').Split('/');
        if (parts.Length < root.Length + 6 || parts[0] != configuration["Cloudinary:CloudName"]?.Trim()
            || parts[1] != "image" || parts[2] != "upload")
            return null;

        var publicId = parts[^(root.Length + 3)..];
        var dot = publicId[^1].IndexOf('.');
        if (dot >= 0)
            publicId[^1] = publicId[^1][..dot];

        return IsGeneratedPublicId(publicId, root) ? string.Join('/', publicId) : null;
    }

    private static bool IsGeneratedPublicId(string[] parts, string[] root) =>
        parts.Length == root.Length + 3
        && parts.Take(root.Length).SequenceEqual(root, StringComparer.Ordinal)
        && root.All(IsSafeSegment)
        && IsUploadFolder(parts[^3])
        && IsSafeSegment(parts[^2])
        && IsSafeSegment(parts[^1]);

    private static bool IsUploadFolder(string folder) => folder is "trips" or "stops" or "journals" or "avatars" or PlacesFolder;

    public static bool IsSafeSegment(string? segment) =>
        !string.IsNullOrEmpty(segment) && segment.All(c => char.IsAsciiLetterOrDigit(c) || c is '_' or '-');
}
