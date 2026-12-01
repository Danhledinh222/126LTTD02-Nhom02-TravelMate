using System.Net.Mail;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Admin;

namespace TravelMate.Api.Validation;

/// <summary>Dữ liệu tạo tài khoản quản trị đã qua kiểm tra và chuẩn hóa an toàn.</summary>
public sealed record ValidatedAdminCreateUserInput(
    string Email,
    string Password,
    string Name,
    string Role);

/// <summary>Kiểm tra dữ liệu đầu vào khi quản trị viên tạo tài khoản mới.</summary>
public static class AdminCreateUserRequestValidator
{
    public const int MaxEmailLength = 256;
    public const int MaxEmailLocalPartLength = 64;
    public const int MinPasswordLength = 8;
    public const int MaxPasswordLength = 128;
    public const int MaxNameLength = 150;

    public static ValidatedAdminCreateUserInput ValidateAndNormalize(CreateAdminUserRequest? request)
    {
        if (request is null)
            throw ValidationError("Dữ liệu không hợp lệ", "Thiếu thông tin tạo tài khoản.");

        var normalizedEmail = ValidateEmail(request.Email);
        var password = ValidatePassword(request.Password);
        var normalizedName = ValidateName(request.Name);
        var exactRole = ValidateExactRole(request.Role);

        return new ValidatedAdminCreateUserInput(normalizedEmail, password, normalizedName, exactRole);
    }

    private static string ValidateEmail(string? rawEmail)
    {
        if (string.IsNullOrWhiteSpace(rawEmail))
            throw ValidationError("Email không hợp lệ", "Email không được để trống.");

        var trimmed = rawEmail.Trim();
        if (trimmed.Length > MaxEmailLength)
            throw ValidationError("Email không hợp lệ", $"Email không được vượt quá {MaxEmailLength} ký tự.");

        if (trimmed.Any(c => char.IsWhiteSpace(c) || char.IsControl(c)))
            throw ValidationError("Email không hợp lệ", "Email không đúng định dạng.");

        if (!MailAddress.TryCreate(trimmed, out var parsed) ||
            !string.Equals(parsed.Address, trimmed, StringComparison.Ordinal))
        {
            throw ValidationError("Email không hợp lệ", "Email không đúng định dạng.");
        }

        if (string.IsNullOrEmpty(parsed.User) || parsed.User.Length > MaxEmailLocalPartLength)
            throw ValidationError("Email không hợp lệ", "Email không đúng định dạng.");

        var host = parsed.Host;
        if (string.IsNullOrEmpty(host) ||
            !host.Contains('.') ||
            host.StartsWith('.') ||
            host.EndsWith('.') ||
            host.Contains("..", StringComparison.Ordinal))
        {
            throw ValidationError("Email không hợp lệ", "Email không đúng định dạng.");
        }

        return trimmed.ToLowerInvariant();
    }

    private static string ValidatePassword(string? rawPassword)
    {
        if (string.IsNullOrWhiteSpace(rawPassword))
            throw ValidationError("Mật khẩu không hợp lệ", "Mật khẩu không được để trống.");

        if (rawPassword.Length < MinPasswordLength || rawPassword.Length > MaxPasswordLength)
        {
            throw ValidationError(
                "Mật khẩu không hợp lệ",
                $"Mật khẩu phải có từ {MinPasswordLength} đến {MaxPasswordLength} ký tự.");
        }

        if (rawPassword.Any(char.IsControl))
            throw ValidationError("Mật khẩu không hợp lệ", "Mật khẩu chứa ký tự không hợp lệ.");

        if (!rawPassword.Any(char.IsLetter) || !rawPassword.Any(char.IsDigit))
            throw ValidationError("Mật khẩu không hợp lệ", "Mật khẩu phải chứa ít nhất một chữ cái và một chữ số.");

        return rawPassword;
    }

    private static string ValidateName(string? rawName)
    {
        if (string.IsNullOrWhiteSpace(rawName))
            throw ValidationError("Tên không hợp lệ", "Tên hiển thị không được để trống.");

        var trimmed = rawName.Trim();
        if (trimmed.Length > MaxNameLength)
            throw ValidationError("Tên không hợp lệ", $"Tên hiển thị không được vượt quá {MaxNameLength} ký tự.");

        if (trimmed.Any(char.IsControl))
            throw ValidationError("Tên không hợp lệ", "Tên hiển thị chứa ký tự không hợp lệ.");

        return trimmed;
    }

    private static string ValidateExactRole(string? rawRole)
    {
        if (rawRole is "user" or "admin")
            return rawRole;

        throw ValidationError("Vai trò không hợp lệ", "Vai trò chỉ chấp nhận chính xác 'user' hoặc 'admin'.");
    }

    private static AppServiceException ValidationError(string title, string detail) =>
        new(StatusCodes.Status400BadRequest, title, detail);
}
