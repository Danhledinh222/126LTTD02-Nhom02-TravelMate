namespace TravelMate.Api.Entities;

/// <summary>Người dùng ứng dụng; định danh chính bởi Firebase UID.</summary>
public class AppUser
{
    /// <summary>Firebase UID — khóa chính, do Firebase Authentication quản lý.</summary>
    public required string Uid { get; set; }

    public required string Email { get; set; }
    public required string Name { get; set; }

    /// <summary>Vai trò trong hệ thống: "user" hoặc "admin".</summary>
    public string Role { get; set; } = "user";

    /// <summary>Trạng thái khóa tài khoản bởi quản trị viên.</summary>
    public bool IsLocked { get; set; }

    /// <summary>Thời điểm xóa mềm (UTC). Giữ nguyên hồ sơ và dữ liệu liên quan.</summary>
    public DateTime? DeletedAt { get; set; }

    internal bool IsBlocked => IsLocked || DeletedAt.HasValue;
    internal bool IsActiveAdmin => !IsBlocked && Role == "admin";

    /// <summary>Vị trí / địa điểm hiển thị trên hồ sơ người dùng.</summary>
    public string? Location { get; set; }

    /// <summary>Ảnh đại diện (URL Cloudinary nếu có).</summary>
    public string? AvatarUrl { get; set; }

    public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedAt { get; set; } = DateTime.UtcNow;

    public ICollection<Trip> Trips { get; set; } = [];
}
