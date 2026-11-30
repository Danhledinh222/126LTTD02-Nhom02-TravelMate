using TravelMate.Api.DTOs.Weather;

namespace TravelMate.Api.Services.Interfaces;

public interface IWeatherService
{
    Task<CurrentWeatherResponse> GetCurrentAsync(WeatherLookupRequest request, CancellationToken cancellationToken = default);
    Task<ForecastWeatherResponse> GetForecastAsync(WeatherLookupRequest request, CancellationToken cancellationToken = default);
}
