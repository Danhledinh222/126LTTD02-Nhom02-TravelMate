using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Data;

/// <summary>DbContext chính của TravelMate kết nối SQL Server qua EF Core.</summary>
public class TravelMateDbContext(DbContextOptions<TravelMateDbContext> options) : DbContext(options)
{
    public DbSet<AppUser> Users => Set<AppUser>();
    public DbSet<Trip> Trips => Set<Trip>();
    public DbSet<TripStop> TripStops => Set<TripStop>();
    public DbSet<TripExpense> TripExpenses => Set<TripExpense>();
    public DbSet<Place> Places => Set<Place>();
    public DbSet<PlaceCategory> PlaceCategories => Set<PlaceCategory>();
    public DbSet<PlaceReview> PlaceReviews => Set<PlaceReview>();
    public DbSet<PlaceReferenceBudget> PlaceReferenceBudgets => Set<PlaceReferenceBudget>();
    internal IQueryable<Place> ActivePlaces => Places.Where(p => !p.IsHidden);
    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        base.OnModelCreating(modelBuilder);

        modelBuilder.Entity<AppUser>(entity =>
        {
            entity.ToTable("Users");
            entity.HasKey(u => u.Uid);
            entity.Property(u => u.Uid)
                .HasMaxLength(128)
                .UseCollation(ExactUserQueries.BinaryCollation)
                .ValueGeneratedNever();
            entity.Property(u => u.Email).HasMaxLength(256).IsRequired();
            entity.Property(u => u.Name).HasMaxLength(150).IsRequired();
            entity.Property(u => u.Role).HasMaxLength(32).HasDefaultValue("user");
            entity.Property(u => u.IsLocked).HasDefaultValue(false);
            entity.Property(u => u.Location).HasMaxLength(200);
            entity.Property(u => u.AvatarUrl).HasMaxLength(500);
            entity.Property(u => u.DeletedAt)
                .HasConversion(
                    value => value,
                    value => value.HasValue ? DateTime.SpecifyKind(value.Value, DateTimeKind.Utc) : null);
            entity.Property(u => u.UpdatedAt)
                .IsConcurrencyToken()
                // SQL stores UTC ticks without DateTime.Kind; restore it for round-trip API versions.
                .HasConversion(value => value, value => DateTime.SpecifyKind(value, DateTimeKind.Utc));
            entity.HasIndex(u => u.Email);
            entity.HasIndex(u => new { u.DeletedAt, u.IsLocked });
        });

        modelBuilder.Entity<Trip>(entity =>
        {
            entity.ToTable("Trips");
            entity.HasKey(t => t.Id);
            entity.Property(t => t.Id).ValueGeneratedNever();
            entity.Property(t => t.OwnerUid)
                .HasMaxLength(128)
                .UseCollation(ExactUserQueries.BinaryCollation)
                .IsRequired();
            entity.Property(t => t.Name).HasMaxLength(200).IsRequired();
            entity.Property(t => t.DestinationId).HasMaxLength(100).IsRequired();
            entity.Property(t => t.DestinationName).HasMaxLength(200).IsRequired();
            entity.Property(t => t.StartDate).HasMaxLength(20).IsRequired();
            entity.Property(t => t.EndDate).HasMaxLength(20).IsRequired();
            entity.Property(t => t.EndedOn).HasMaxLength(20);
            entity.Property(t => t.CoverImageUrl).HasMaxLength(500);
            entity.Property(t => t.TravelType).HasMaxLength(80).IsRequired();
            var interestsProperty = entity.Property(t => t.InterestsJson).HasDefaultValue("[]");
            if (Database.IsSqlServer())
                interestsProperty.HasColumnType("nvarchar(max)");
            entity.Property(t => t.Pace).HasMaxLength(60).IsRequired();
            entity.Property(t => t.UpdatedAt).IsConcurrencyToken();

            entity.HasIndex(t => new { t.OwnerUid, t.UpdatedAt });

            entity.HasOne(t => t.Owner)
                .WithMany(u => u.Trips)
                .HasForeignKey(t => t.OwnerUid)
                .OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<TripStop>(entity =>
        {
            entity.ToTable("TripStops", table => table.HasCheckConstraint("CK_TripStops_PlannedCoordinates",
                "([Latitude] IS NULL AND [Longitude] IS NULL) OR " +
                "([Latitude] IS NOT NULL AND [Longitude] IS NOT NULL AND " +
                "[Latitude] BETWEEN -90 AND 90 AND [Longitude] BETWEEN -180 AND 180 AND " +
                "([Latitude] <> 0 OR [Longitude] <> 0))"));
            entity.HasKey(s => s.Id);
            entity.Property(s => s.Id).ValueGeneratedNever();
            entity.Property(s => s.Title).HasMaxLength(200).IsRequired();
            entity.Property(s => s.Category).HasMaxLength(80).IsRequired();
            entity.Property(s => s.ImageName).HasMaxLength(120);
            entity.Property(s => s.ImageUrl).HasMaxLength(500);
            entity.Property(s => s.Time).HasMaxLength(20).HasDefaultValue("09:00");
            entity.Property(s => s.Description).HasMaxLength(2000).HasDefaultValue(string.Empty);
            entity.Property(s => s.PlaceId).HasMaxLength(120);

            entity.HasIndex(s => new { s.TripId, s.Position });

            entity.HasOne(s => s.Trip)
                .WithMany(t => t.Stops)
                .HasForeignKey(s => s.TripId)
                .OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<TripExpense>(entity =>
        {
            entity.ToTable("TripExpenses");
            entity.HasKey(e => e.Id);
            entity.Property(e => e.Id).ValueGeneratedNever();
            entity.Property(e => e.Title).HasMaxLength(200).IsRequired();
            entity.Property(e => e.Date).HasMaxLength(20).IsRequired();
            entity.Property(e => e.Note).HasMaxLength(1000).HasDefaultValue(string.Empty);

            entity.HasIndex(e => new { e.TripId, e.Position });

            entity.HasOne(e => e.Trip)
                .WithMany(t => t.Expenses)
                .HasForeignKey(e => e.TripId)
                .OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<PlaceReferenceBudget>(entity =>
        {
            entity.ToTable("PlaceReferenceBudgets", table => table.HasCheckConstraint("CK_PlaceReferenceBudgets_CompleteRange",
                "([MinVndPerPerson] IS NULL AND [MaxVndPerPerson] IS NULL AND [Includes] IS NULL) OR " +
                "([MinVndPerPerson] IS NOT NULL AND [MaxVndPerPerson] IS NOT NULL AND [Includes] IS NOT NULL AND " +
                $"[MinVndPerPerson] BETWEEN 0 AND [MaxVndPerPerson] AND [MaxVndPerPerson] <= {PlaceReferenceBudget.MaxAmount} AND TRIM([Includes]) <> '')"));
            entity.HasKey(b => b.PlaceId);
            entity.Property(b => b.PlaceId).HasMaxLength(120).ValueGeneratedNever();
            entity.Property(b => b.Includes).HasMaxLength(PlaceReferenceBudget.IncludesMaxLength);
            entity.HasOne<Place>().WithOne().HasForeignKey<PlaceReferenceBudget>(b => b.PlaceId);
        });

        modelBuilder.Entity<PlaceReview>(entity =>
        {
            entity.ToTable("PlaceReviews", table =>
            {
                table.HasCheckConstraint("CK_PlaceReviews_Stars", "[Stars] BETWEEN 1 AND 5");
                table.HasCheckConstraint("CK_PlaceReviews_Status", "[Status] BETWEEN 0 AND 3");
            });
            entity.HasKey(r => new { r.PlaceId, r.OwnerUid });
            entity.Property(r => r.PlaceId).HasMaxLength(120);
            entity.Property(r => r.OwnerUid).HasMaxLength(128).UseCollation(ExactUserQueries.BinaryCollation);
            entity.Property(r => r.Text).HasMaxLength(2000).IsRequired();
            entity.Property(r => r.UpdatedAt).HasConversion(v => v, v => DateTime.SpecifyKind(v, DateTimeKind.Utc));
            entity.Property(r => r.Status).HasDefaultValue(ReviewStatus.Valid);
            entity.HasIndex(r => new { r.PlaceId, r.UpdatedAt });
            entity.HasIndex(r => new { r.Status, r.UpdatedAt });
            entity.HasOne(r => r.Place).WithMany().HasForeignKey(r => r.PlaceId);
            entity.HasOne(r => r.Owner).WithMany().HasForeignKey(r => r.OwnerUid);
        });

        modelBuilder.Entity<PlaceCategory>(entity =>
        {
            entity.ToTable("PlaceCategories");
            entity.HasKey(c => c.Code);
            entity.Property(c => c.Code).HasMaxLength(64).ValueGeneratedNever();
            entity.Property(c => c.Name).HasMaxLength(80);
            entity.Property(c => c.NormalizedName).HasMaxLength(100);
            entity.HasIndex(c => c.NormalizedName).IsUnique();
            entity.Property(c => c.Description).HasMaxLength(500);
            entity.Property(c => c.Icon).HasMaxLength(16);
            entity.Property(c => c.Version).IsConcurrencyToken();
            entity.HasData(PlaceCategory.BuiltInCategories());
        });

        modelBuilder.Entity<Place>(entity =>
        {
            entity.ToTable("Places", table =>
            {
                table.HasCheckConstraint("CK_Places_Latitude", "[Latitude] >= -90 AND [Latitude] <= 90");
                table.HasCheckConstraint("CK_Places_Longitude", "[Longitude] >= -180 AND [Longitude] <= 180");
            });
            entity.HasKey(p => p.Id);
            entity.Property(p => p.Id).HasMaxLength(120).ValueGeneratedNever();
            entity.Property(p => p.Name).HasMaxLength(200).IsRequired();
            entity.Property(p => p.Description).HasMaxLength(4000).IsRequired();
            entity.Property(p => p.Category).HasMaxLength(64).IsRequired();
            entity.Property(p => p.RegionId).HasMaxLength(100).IsRequired();
            entity.Property(p => p.RegionName).HasMaxLength(200).IsRequired();
            entity.Property(p => p.CountryCode).HasMaxLength(8).IsRequired();
            entity.Property(p => p.Latitude).IsRequired();
            entity.Property(p => p.Longitude).IsRequired();
            entity.Property(p => p.SourceUrl).HasMaxLength(500).IsRequired();
            entity.Property(p => p.VerifiedOn).IsRequired();
            entity.Property(p => p.SuggestedVisitTime).HasMaxLength(Place.SuggestedVisitTimeMaxLength);
            entity.Property(p => p.SuggestedDuration).HasMaxLength(Place.SuggestedDurationMaxLength);
            entity.Property(p => p.ImageUrl).HasMaxLength(500);
            entity.Property(p => p.ImageSourceUrl).HasMaxLength(500);
            entity.Property(p => p.ImageCredit).HasMaxLength(300);
            entity.Property(p => p.ImageLicense).HasMaxLength(200);
            entity.Property(p => p.NormalizedName).HasMaxLength(200).IsRequired();
            entity.Property(p => p.NormalizedRegionName).HasMaxLength(200).IsRequired();
            entity.Property(p => p.NormalizedDescription).HasMaxLength(4000).IsRequired();
            entity.Property(p => p.IsAdminManaged).HasDefaultValue(true);
            entity.Property(p => p.IsHidden).HasDefaultValue(false);
            entity.Property(p => p.IsHomeFeatured).HasDefaultValue(false);
            entity.Property(p => p.UpdatedAt)
                .IsConcurrencyToken()
                // SQL stores UTC ticks without DateTime.Kind; restore it for round-trip API versions.
                .HasConversion(value => value, value => DateTime.SpecifyKind(value, DateTimeKind.Utc))
                .HasDefaultValueSql(Database.IsSqlServer() ? "GETUTCDATE()" : "CURRENT_TIMESTAMP");

            entity.HasIndex(p => new { p.RegionId, p.Category, p.Id });
            entity.HasIndex(p => p.Category);
            entity.HasOne(p => p.CategoryEntry).WithMany().HasForeignKey(p => p.Category)
                .OnDelete(DeleteBehavior.Restrict);
            entity.HasIndex(p => p.NormalizedName);
            entity.HasIndex(p => p.NormalizedRegionName);
            entity.HasIndex(p => new { p.Latitude, p.Longitude });
        });
    }
}
