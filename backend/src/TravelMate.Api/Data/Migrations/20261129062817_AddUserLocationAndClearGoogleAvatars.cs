using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace TravelMate.Api.Data.Migrations
{
    /// <inheritdoc />
    public partial class AddUserLocationAndClearGoogleAvatars : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<string>(
                name: "Location",
                table: "Users",
                type: "nvarchar(200)",
                maxLength: 200,
                nullable: true);

            // Xóa an toàn các URL ảnh đại diện tự động lấy từ Google OAuth trước đây; không đụng tới Cloudinary, Places hay ảnh tùy chọn khác.
            migrationBuilder.Sql(
                """
                UPDATE [Users]
                SET [AvatarUrl] = NULL,
                    [UpdatedAt] = SYSUTCDATETIME()
                WHERE [AvatarUrl] IS NOT NULL
                  AND (
                      [AvatarUrl] COLLATE Latin1_General_100_BIN2 LIKE N'https://lh[3-6].googleusercontent.com/a/[a-zA-Z0-9_-]%'
                      OR [AvatarUrl] COLLATE Latin1_General_100_BIN2 LIKE N'https://lh[3-6].googleusercontent.com/a-/[a-zA-Z0-9_-]%'
                  )
                  AND [AvatarUrl] NOT LIKE N'%[?#]%'
                  AND SUBSTRING([AvatarUrl], CHARINDEX(N'.com/a', [AvatarUrl]) + 6, 500) NOT LIKE N'%/%/%';
                """);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "Location",
                table: "Users");
        }
    }
}
