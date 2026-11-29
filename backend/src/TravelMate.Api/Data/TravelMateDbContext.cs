using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Data;

/// <summary>DbContext chính của TravelMate kết nối SQL Server qua EF Core.</summary>
public class TravelMateDbContext(DbContextOptions<TravelMateDbContext> options) : DbContext(options)
{
    private const string FirebaseUidCollation = "Latin1_General_100_BIN2";

    public DbSet<AppUser> Users => Set<AppUser>();
    public DbSet<Trip> Trips => Set<Trip>();
    public DbSet<TripStop> TripStops => Set<TripStop>();
    public DbSet<TripExpense> TripExpenses => Set<TripExpense>();

    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        base.OnModelCreating(modelBuilder);

        modelBuilder.Entity<AppUser>(entity =>
        {
            entity.ToTable("Users");
            entity.HasKey(u => u.Uid);
            entity.Property(u => u.Uid)
                .HasMaxLength(128)
                .UseCollation(FirebaseUidCollation)
                .ValueGeneratedNever();
            entity.Property(u => u.Email).HasMaxLength(256).IsRequired();
            entity.Property(u => u.Name).HasMaxLength(150).IsRequired();
            entity.Property(u => u.Role).HasMaxLength(32).HasDefaultValue("user");
            entity.Property(u => u.IsLocked).HasDefaultValue(false);
            entity.Property(u => u.Location).HasMaxLength(200);
            entity.Property(u => u.AvatarUrl).HasMaxLength(500);
            entity.Property(u => u.UpdatedAt).IsConcurrencyToken();
            entity.HasIndex(u => u.Email);
        });

        modelBuilder.Entity<Trip>(entity =>
        {
            entity.ToTable("Trips");
            entity.HasKey(t => t.Id);
            entity.Property(t => t.Id).ValueGeneratedNever();
            entity.Property(t => t.OwnerUid)
                .HasMaxLength(128)
                .UseCollation(FirebaseUidCollation)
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
            entity.ToTable("TripStops");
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
    }
}
