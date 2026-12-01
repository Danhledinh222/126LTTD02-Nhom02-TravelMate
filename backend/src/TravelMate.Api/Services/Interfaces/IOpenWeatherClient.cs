using TravelMate.Api.DTOs.Weather;

namespace TravelMate.Api.Services.Interfaces;

public interface IOpenWeatherClient
{
    Task<CurrentWeatherResponse> GetCurrentAsync(double latitude, double longitude, CancellationToken cancellationToken = default);
    Task<ForecastWeatherResponse> GetForecastAsync(double latitude, double longitude, CancellationToken cancellationToken = default);
}
