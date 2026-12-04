using System.Text.RegularExpressions;
using TravelMate.Api.Common;

namespace TravelMate.Api.Validation;

internal static partial class AdminCategoryValidation
{
    [GeneratedRegex(@"\A[a-z0-9][a-z0-9_-]{0,63}\z", RegexOptions.CultureInvariant)]
    private static partial Regex CodePattern();

    internal static string Code(string? value) => value is not null && CodePattern().IsMatch(value)
        ? value : throw Invalid("Mã danh mục phải dài 1–64 ký tự, chỉ gồm a-z, 0-9, _ hoặc - và bắt đầu bằng chữ hoặc số.");

    internal static string Name(string? value) => Text(value, 80, required: true);
    internal static string Description(string? value) => Text(value, 500, required: false);

    internal static string Icon(string? value) => value switch
    {
        null => "star",
        "beach" or "nature" or "food" or "culture" or "city" or "star" => value,
        _ => throw Invalid("Biểu tượng danh mục không hợp lệ.")
    };

    internal static Guid Version(Guid? value) => value is Guid version && version != Guid.Empty
        ? version : throw Invalid("Phiên bản danh mục (version) là bắt buộc.");

    private static string Text(string? raw, int limit, bool required)
    {
        var value = raw?.Trim() ?? string.Empty;
        if ((required && value.Length == 0) || value.Length > limit ||
            value.Any(c => char.IsControl(c) && (required || c is not ('\n' or '\r' or '\t'))))
            throw Invalid(required ? "Tên danh mục không hợp lệ (tối đa 80 ký tự)." : "Mô tả không hợp lệ (tối đa 500 ký tự).");
        return value;
    }

    internal static AppServiceException Invalid(string detail) =>
        new(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", detail);
}
