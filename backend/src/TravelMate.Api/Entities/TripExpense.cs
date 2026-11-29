namespace TravelMate.Api.Entities;

/// <summary>Khoản chi tiêu thực tế trong chuyến đi.</summary>
public class TripExpense
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid TripId { get; set; }
    public int Position { get; set; }

    public required string Title { get; set; }

    /// <summary>Số tiền chi (VNĐ).</summary>
    public long Amount { get; set; }

    /// <summary>Ngày chi dạng "yyyy-MM-dd".</summary>
    public required string Date { get; set; }

    /// <summary>Liên kết đến điểm dừng (tùy chọn).</summary>
    public Guid? StopId { get; set; }

    public string Note { get; set; } = string.Empty;

    public Trip? Trip { get; set; }
}
