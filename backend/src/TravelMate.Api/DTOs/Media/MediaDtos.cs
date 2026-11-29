namespace TravelMate.Api.DTOs.Media;

/// <summary>Kết quả sau khi tải ảnh lên Cloudinary.</summary>
public sealed record MediaUploadResponse(
    string Url,
    string PublicId,
    int Width,
    int Height,
    string Format,
    long Bytes
);
