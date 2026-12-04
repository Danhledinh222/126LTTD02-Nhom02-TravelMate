using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace TravelMate.Api.Data.Migrations
{
    /// <inheritdoc />
    public partial class AddHomeFeaturedPlaces : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<bool>(
                name: "IsHomeFeatured",
                table: "Places",
                type: "bit",
                nullable: false,
                defaultValue: false);

            // One-time editorial selection across North, Central and South Vietnam.
            // EXEC defers compilation until the new column exists in an idempotent script.
            migrationBuilder.Sql("""
                EXEC(N'
                    DECLARE @now datetime2(7) = SYSUTCDATETIME();
                    UPDATE [dbo].[Places]
                    SET [IsHomeFeatured] = 1,
                        [UpdatedAt] = CASE WHEN [UpdatedAt] >= @now THEN DATEADD(nanosecond, 100, [UpdatedAt]) ELSE @now END
                    WHERE [IsHidden] = 0 AND [CountryCode] = N''VN''
                      AND (([Id] = N''hoan_kiem'' AND [RegionId] = N''ha_noi'')
                        OR ([Id] = N''my_khe'' AND [RegionId] = N''da_nang'')
                        OR ([Id] = N''ben_ninh_kieu'' AND [RegionId] = N''can_tho''));');
                """);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "IsHomeFeatured",
                table: "Places");
        }
    }
}
