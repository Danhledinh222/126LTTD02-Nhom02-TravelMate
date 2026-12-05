namespace TravelMate.Api.DTOs.Admin;

public sealed record AdminCategoryResponse(
    string Code,
    string Name,
    string Description,
    string Icon,
    bool IsHidden,
    bool IsBuiltIn,
    int PlaceCount,
    Guid Version);

public record AdminCategoryFields(string? Name, string? Description, string? Icon);
public sealed record CreateAdminCategoryRequest(string? Code, string? Name, string? Description, string? Icon)
    : AdminCategoryFields(Name, Description, Icon);
public sealed record UpdateAdminCategoryRequest(string? Name, string? Description, string? Icon, Guid? Version)
    : AdminCategoryFields(Name, Description, Icon);
public sealed record SetAdminCategoryVisibilityRequest(bool? IsHidden, Guid? Version);
