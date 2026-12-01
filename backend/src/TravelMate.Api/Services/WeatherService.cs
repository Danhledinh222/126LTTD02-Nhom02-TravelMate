using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Weather;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Điều phối truy vấn thời tiết theo mã địa điểm danh mục hoặc tọa độ đã kiểm tra.</summary>
public sealed class WeatherService(
    TravelMateDbContext db,
    IOpenWeatherClient openWeatherClient) : IWeatherService
{
    public async Task<CurrentWeatherResponse> GetCurrentAsync(
        WeatherLookupRequest request,
        CancellationToken cancellationToken = default)
    {
        var (latitude, longitude) = await ResolveCoordinatesAsync(request, cancellationToken);
        return await openWeatherClient.GetCurrentAsync(latitude, longitude, cancellationToken);
    }

    public async Task<ForecastWeatherResponse> GetForecastAsync(
        WeatherLookupRequest request,
        CancellationToken cancellationToken = default)
    {
        var (latitude, longitude) = await ResolveCoordinatesAsync(request, cancellationToken);
        return await openWeatherClient.GetForecastAsync(latitude, longitude, cancellationToken);
    }

    private async Task<(double Latitude, double Longitude)> ResolveCoordinatesAsync(
        WeatherLookupRequest request,
        CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(request);

        if (request.PlaceId is not null && string.IsNullOrWhiteSpace(request.PlaceId))
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                "Mã địa điểm không được để trống.");
        }

        var trimmedPlaceId = request.PlaceId?.Trim();
        var hasPlaceId = !string.IsNullOrEmpty(trimmedPlaceId);
        var hasAnyCoordinate = request.Latitude.HasValue || request.Longitude.HasValue;

        if (hasPlaceId && hasAnyCoordinate)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                "Chỉ truyền mã địa điểm hoặc cặp tọa độ, không truyền đồng thời cả hai.");
        }

        if (hasPlaceId)
        {
            if (trimmedPlaceId!.Length > 120)
            {
                throw new AppServiceException(
                    StatusCodes.Status400BadRequest,
                    "Dữ liệu không hợp lệ",
                    "Mã địa điểm không hợp lệ.");
            }

            var placeCoords = await db.ActivePlaces
                .AsNoTracking()
                .Where(p => p.Id == trimmedPlaceId)
                .Select(p => new { p.Latitude, p.Longitude })
                .FirstOrDefaultAsync(cancellationToken)
                ?? throw new AppServiceException(
                    StatusCodes.Status404NotFound,
                    "Không tìm thấy",
                    "Không tìm thấy địa điểm.");

            ValidateCoordinates(placeCoords.Latitude, placeCoords.Longitude);
            return (placeCoords.Latitude, placeCoords.Longitude);
        }

        if (!request.Latitude.HasValue || !request.Longitude.HasValue)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                "Cần cung cấp mã địa điểm hoặc đầy đủ vĩ độ và kinh độ.");
        }

        ValidateCoordinates(request.Latitude.Value, request.Longitude.Value);
        return (request.Latitude.Value, request.Longitude.Value);
    }

    private static void ValidateCoordinates(double latitude, double longitude)
    {
        if (!double.IsFinite(latitude) || latitude is < -90.0 or > 90.0)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                "Vĩ độ phải nằm trong khoảng từ -90 đến 90.");
        }

        if (!double.IsFinite(longitude) || longitude is < -180.0 or > 180.0)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                "Kinh độ phải nằm trong khoảng từ -180 đến 180.");
        }
    }
}
