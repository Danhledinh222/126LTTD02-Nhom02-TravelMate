namespace TravelMate.Api.Entities;

/// <summary>Điểm dừng thuộc một chuyến đi.</summary>
public class TripStop
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid TripId { get; set; }
    public int Position { get; set; }

    public required string Title { get; set; }
    public required string Category { get; set; }

    /// <summary>Tên ảnh drawable cục bộ (dùng làm fallback phía Android).</summary>
    public string? ImageName { get; set; }

    /// <summary>Đường dẫn ảnh thực tế trên Cloudinary (nếu có).</summary>
    public string? ImageUrl { get; set; }

    /// <summary>Chi phí dự kiến (VNĐ).</summary>
    public long Cost { get; set; }

    public int Day { get; set; }

    /// <summary>Giờ dự kiến dạng "HH:mm".</summary>
    public string Time { get; set; } = "09:00";

    public string Description { get; set; } = string.Empty;
    public string? PlaceId { get; set; }

    // Tọa độ điểm dừng dự kiến trong lịch trình, không phải vị trí GPS của thiết bị.
    public double? Latitude { get; set; }
    public double? Longitude { get; set; }

    public Trip? Trip { get; set; }
}
