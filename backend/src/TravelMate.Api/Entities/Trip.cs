namespace TravelMate.Api.Entities;

/// <summary>Chuyến đi của người dùng lưu trên SQL Server.</summary>
public class Trip
{
    public Guid Id { get; set; } = Guid.NewGuid();

    /// <summary>Firebase UID của chủ sở hữu — luôn lấy từ token đã xác thực.</summary>
    public required string OwnerUid { get; set; }

    public required string Name { get; set; }
    public required string DestinationId { get; set; }
    public required string DestinationName { get; set; }

    /// <summary>Ngày bắt đầu dạng "yyyy-MM-dd".</summary>
    public required string StartDate { get; set; }

    /// <summary>Ngày kết thúc dự kiến dạng "yyyy-MM-dd".</summary>
    public required string EndDate { get; set; }

    /// <summary>Ngày kết thúc thực tế, null nếu chưa hoàn thành.</summary>
    public string? EndedOn { get; set; }

    /// <summary>Đường dẫn ảnh bìa chuyến đi (URL Cloudinary).</summary>
    public string? CoverImageUrl { get; set; }

    /// <summary>Ngân sách dự kiến (VNĐ).</summary>
    public long Budget { get; set; }

    public int People { get; set; }
    public required string TravelType { get; set; }

    /// <summary>Danh sách sở thích lưu dạng JSON string.</summary>
    public string InterestsJson { get; set; } = "[]";

    public required string Pace { get; set; }
    public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedAt { get; set; } = DateTime.UtcNow;

    public AppUser? Owner { get; set; }
    public ICollection<TripStop> Stops { get; set; } = [];
    public ICollection<TripExpense> Expenses { get; set; } = [];
}
