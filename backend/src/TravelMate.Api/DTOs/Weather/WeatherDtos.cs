using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;

namespace TravelMate.Api.DTOs.Weather;

public sealed class WeatherLookupRequest
{
    [StringLength(120)]
    public string? PlaceId { get; init; }

    [Range(-90.0, 90.0)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? Latitude { get; init; }

    [Range(-180.0, 180.0)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? Longitude { get; init; }
}

public sealed record CurrentWeatherResponse(
    [property: JsonPropertyName("cod")] int Cod,
    [property: JsonPropertyName("dt")] long Dt,
    [property: JsonPropertyName("timezone")] int Timezone,
    [property: JsonPropertyName("main")] CurrentWeatherMainDto? Main,
    [property: JsonPropertyName("wind")] WeatherWindDto? Wind,
    [property: JsonPropertyName("weather")] IReadOnlyList<WeatherConditionDto> Weather);

public sealed record CurrentWeatherMainDto(
    [property: JsonPropertyName("temp")] double? Temp,
    [property: JsonPropertyName("feels_like")] double? FeelsLike,
    [property: JsonPropertyName("humidity")] double? Humidity);

public sealed record WeatherConditionDto(
    [property: JsonPropertyName("id")] int? Id,
    [property: JsonPropertyName("description")] string Description,
    [property: JsonPropertyName("icon")] string Icon);

public sealed record WeatherWindDto(
    [property: JsonPropertyName("speed")] double? Speed);

public sealed record ForecastWeatherResponse(
    [property: JsonPropertyName("cod")] string Cod,
    [property: JsonPropertyName("city")] ForecastCityDto City,
    [property: JsonPropertyName("list")] IReadOnlyList<ForecastSlotDto> List);

public sealed record ForecastCityDto(
    [property: JsonPropertyName("timezone")] int Timezone);

public sealed record ForecastSlotDto(
    [property: JsonPropertyName("dt")] long Dt,
    [property: JsonPropertyName("main")] ForecastMainDto? Main,
    [property: JsonPropertyName("pop")] double? Pop,
    [property: JsonPropertyName("wind")] WeatherWindDto? Wind,
    [property: JsonPropertyName("weather")] IReadOnlyList<WeatherConditionDto> Weather);

public sealed record ForecastMainDto(
    [property: JsonPropertyName("temp")] double? Temp);
