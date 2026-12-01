using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace TravelMate.Api.Data.Migrations
{
    /// <inheritdoc />
    public partial class ProtectAdminManagedPlaces : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<bool>(
                name: "IsAdminManaged",
                table: "Places",
                type: "bit",
                nullable: false,
                defaultValue: true);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "IsAdminManaged",
                table: "Places");
        }
    }
}
