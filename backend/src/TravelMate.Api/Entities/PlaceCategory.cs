namespace TravelMate.Api.Entities;

/// <summary>A catalog category; Code is an immutable public contract.</summary>
public sealed class PlaceCategory
{
    public required string Code { get; init; }
    public required string Name { get; set; }
    public required string NormalizedName { get; set; }
    public string Description { get; set; } = string.Empty;
    public string Icon { get; set; } = "star";
    public bool IsHidden { get; set; }
    public Guid Version { get; set; }

    internal static bool IsPlannerCode(string code) => code is "beach" or "nature" or "food" or "culture";

    internal static PlaceCategory[] BuiltInCategories() =>
    [
        new() { Code = "beach", Name = "Biển", NormalizedName = "bien", Icon = "beach", Version = new("8e210953-a2a3-4abe-813d-173875c898e8") },
        new() { Code = "nature", Name = "Thiên nhiên", NormalizedName = "thien nhien", Icon = "nature", Version = new("60bb09c0-0f1b-4b54-a085-03faa01a5245") },
        new() { Code = "food", Name = "Ẩm thực", NormalizedName = "am thuc", Icon = "food", Version = new("c0495f65-40da-4969-b6a9-f05aac9654e5") },
        new() { Code = "culture", Name = "Văn hóa", NormalizedName = "van hoa", Icon = "culture", Version = new("ac416c4b-9eb0-4dd9-a777-64f22b32f9d2") }
    ];
}
