using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace TravelMate.Api.Data.Migrations
{
    /// <inheritdoc />
    public partial class AddTripStopCoordinates : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<double>(
                name: "Latitude",
                table: "TripStops",
                type: "float",
                nullable: true);

            migrationBuilder.AddColumn<double>(
                name: "Longitude",
                table: "TripStops",
                type: "float",
                nullable: true);

            migrationBuilder.AddCheckConstraint(
                name: "CK_TripStops_PlannedCoordinates",
                table: "TripStops",
                sql: "([Latitude] IS NULL AND [Longitude] IS NULL) OR ([Latitude] IS NOT NULL AND [Longitude] IS NOT NULL AND [Latitude] BETWEEN -90 AND 90 AND [Longitude] BETWEEN -180 AND 180 AND ([Latitude] <> 0 OR [Longitude] <> 0))");
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropCheckConstraint(
                name: "CK_TripStops_PlannedCoordinates",
                table: "TripStops");

            migrationBuilder.DropColumn(
                name: "Latitude",
                table: "TripStops");

            migrationBuilder.DropColumn(
                name: "Longitude",
                table: "TripStops");
        }
    }
}
