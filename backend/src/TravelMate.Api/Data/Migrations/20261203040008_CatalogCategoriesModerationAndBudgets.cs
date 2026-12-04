using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

#pragma warning disable CA1814 // Prefer jagged arrays over multidimensional

namespace TravelMate.Api.Data.Migrations
{
    /// <inheritdoc />
    public partial class CatalogCategoriesModerationAndBudgets : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<Guid>(
                name: "ModerationRevision",
                table: "PlaceReviews",
                type: "uniqueidentifier",
                nullable: true);

            migrationBuilder.AddColumn<string>(
                name: "ReportReason",
                table: "PlaceReviews",
                type: "nvarchar(500)",
                maxLength: 500,
                nullable: true);

            migrationBuilder.AddColumn<int>(
                name: "Status",
                table: "PlaceReviews",
                type: "int",
                nullable: false,
                defaultValue: 0);

            migrationBuilder.CreateTable(
                name: "PlaceCategories",
                columns: table => new
                {
                    Code = table.Column<string>(type: "nvarchar(64)", maxLength: 64, nullable: false),
                    Name = table.Column<string>(type: "nvarchar(80)", maxLength: 80, nullable: false),
                    NormalizedName = table.Column<string>(type: "nvarchar(100)", maxLength: 100, nullable: false),
                    Description = table.Column<string>(type: "nvarchar(500)", maxLength: 500, nullable: false),
                    Icon = table.Column<string>(type: "nvarchar(16)", maxLength: 16, nullable: false),
                    IsHidden = table.Column<bool>(type: "bit", nullable: false),
                    Version = table.Column<Guid>(type: "uniqueidentifier", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_PlaceCategories", x => x.Code);
                });

            migrationBuilder.CreateTable(
                name: "PlaceReferenceBudgets",
                columns: table => new
                {
                    PlaceId = table.Column<string>(type: "nvarchar(120)", maxLength: 120, nullable: false),
                    MinVndPerPerson = table.Column<int>(type: "int", nullable: true),
                    MaxVndPerPerson = table.Column<int>(type: "int", nullable: true),
                    Includes = table.Column<string>(type: "nvarchar(360)", maxLength: 360, nullable: true)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_PlaceReferenceBudgets", x => x.PlaceId);
                    table.CheckConstraint("CK_PlaceReferenceBudgets_CompleteRange", "([MinVndPerPerson] IS NULL AND [MaxVndPerPerson] IS NULL AND [Includes] IS NULL) OR ([MinVndPerPerson] IS NOT NULL AND [MaxVndPerPerson] IS NOT NULL AND [Includes] IS NOT NULL AND [MinVndPerPerson] BETWEEN 0 AND [MaxVndPerPerson] AND [MaxVndPerPerson] <= 100000000 AND TRIM([Includes]) <> '')");
                    table.ForeignKey(
                        name: "FK_PlaceReferenceBudgets_Places_PlaceId",
                        column: x => x.PlaceId,
                        principalTable: "Places",
                        principalColumn: "Id",
                        onDelete: ReferentialAction.Cascade);
                });

            migrationBuilder.InsertData(
                table: "PlaceCategories",
                columns: new[] { "Code", "Description", "Icon", "IsHidden", "Name", "NormalizedName", "Version" },
                values: new object[,]
                {
                    { "beach", "", "beach", false, "Biển", "bien", new Guid("8e210953-a2a3-4abe-813d-173875c898e8") },
                    { "culture", "", "culture", false, "Văn hóa", "van hoa", new Guid("ac416c4b-9eb0-4dd9-a777-64f22b32f9d2") },
                    { "food", "", "food", false, "Ẩm thực", "am thuc", new Guid("c0495f65-40da-4969-b6a9-f05aac9654e5") },
                    { "nature", "", "nature", false, "Thiên nhiên", "thien nhien", new Guid("60bb09c0-0f1b-4b54-a085-03faa01a5245") }
                });

            migrationBuilder.CreateIndex(
                name: "IX_PlaceReviews_Status_UpdatedAt",
                table: "PlaceReviews",
                columns: new[] { "Status", "UpdatedAt" });

            migrationBuilder.AddCheckConstraint(
                name: "CK_PlaceReviews_Status",
                table: "PlaceReviews",
                sql: "[Status] BETWEEN 0 AND 3");

            migrationBuilder.CreateIndex(
                name: "IX_PlaceCategories_NormalizedName",
                table: "PlaceCategories",
                column: "NormalizedName",
                unique: true);

            // Preserve valid extra codes from earlier manual catalog imports. Never guess a mapping,
            // rewrite a place, or silently remove it to satisfy the new FK.
            migrationBuilder.Sql("""
                IF EXISTS (SELECT 1 FROM [Places] WHERE
                    [Category] COLLATE Latin1_General_100_BIN2 NOT LIKE '[a-z0-9]%' OR
                    [Category] COLLATE Latin1_General_100_BIN2 LIKE '%[^a-z0-9_-]%' OR
                    DATALENGTH([Category]) <> DATALENGTH(RTRIM([Category])))
                    THROW 51000, 'Invalid legacy Places.Category. Reconcile non-code values before migrating.', 1;
                INSERT INTO [PlaceCategories] ([Code], [Name], [NormalizedName], [Description], [Icon], [IsHidden], [Version])
                    SELECT codes.[Category], N'Danh mục ' + codes.[Category], N'danh muc ' + codes.[Category], N'', N'star', 0, NEWID()
                    FROM (SELECT DISTINCT [Category] FROM [Places]) codes
                    WHERE NOT EXISTS (SELECT 1 FROM [PlaceCategories] c WHERE c.[Code] = codes.[Category]);
                """);

            migrationBuilder.AddForeignKey(
                name: "FK_Places_PlaceCategories_Category",
                table: "Places",
                column: "Category",
                principalTable: "PlaceCategories",
                principalColumn: "Code",
                onDelete: ReferentialAction.Restrict);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropForeignKey(
                name: "FK_Places_PlaceCategories_Category",
                table: "Places");

            migrationBuilder.DropTable(
                name: "PlaceCategories");

            migrationBuilder.DropTable(
                name: "PlaceReferenceBudgets");

            migrationBuilder.DropIndex(
                name: "IX_PlaceReviews_Status_UpdatedAt",
                table: "PlaceReviews");

            migrationBuilder.DropCheckConstraint(
                name: "CK_PlaceReviews_Status",
                table: "PlaceReviews");

            migrationBuilder.DropColumn(
                name: "ModerationRevision",
                table: "PlaceReviews");

            migrationBuilder.DropColumn(
                name: "ReportReason",
                table: "PlaceReviews");

            migrationBuilder.DropColumn(
                name: "Status",
                table: "PlaceReviews");
        }
    }
}
