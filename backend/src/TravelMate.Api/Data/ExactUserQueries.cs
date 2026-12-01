using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Data;

internal static class ExactUserQueries
{
    internal const string BinaryCollation = "Latin1_General_100_BIN2";

    // Uid and OwnerUid already use BIN2, but even BIN2 pads strings for equality on SQL Server.
    // nvarchar stores two bytes per UTF-16 code unit; LEN would ignore trailing spaces.
    internal static IQueryable<AppUser> WithExactUid(this TravelMateDbContext db, string uid) =>
        db.Database.IsSqlServer()
            ? db.Users.Where(u => u.Uid == uid && EF.Functions.DataLength(u.Uid) == uid.Length * 2)
            : db.Users.Where(u => u.Uid == uid);

    internal static IQueryable<Trip> OwnedTrips(this TravelMateDbContext db, string uid) =>
        db.Database.IsSqlServer()
            ? db.Trips.Where(t => t.OwnerUid == uid && EF.Functions.DataLength(t.OwnerUid) == uid.Length * 2)
            : db.Trips.Where(t => t.OwnerUid == uid);

    internal static IQueryable<AppUser> WithExactRole(this IQueryable<AppUser> users, string role, bool sqlServer) =>
        sqlServer
            ? users.Where(u => EF.Functions.Collate(u.Role, BinaryCollation) == role &&
                               EF.Functions.DataLength(u.Role) == role.Length * 2)
            : users.Where(u => u.Role == role);
}
