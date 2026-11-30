using System.Net;
using System.Net.Http.Json;
using System.Text.Json;
using TravelMate.Api.DTOs.Trips;

namespace TravelMate.Api.Tests;

public sealed class TripStopCoordinatesApiTests : AuthenticatedApiTestBase
{
    private const string TripsPath = "/api/trips";
    private const string OwnerUid = "CoordinateOwner";
    private const string CaseVariantUid = "coordinateowner";
    private const string ValidPair = "\"latitude\":16.0544,\"longitude\":108.2022";
    private const string NullPair = "\"latitude\":null,\"longitude\":null";

    [Theory]
    [InlineData("")]
    [InlineData(NullPair)]
    public async Task Create_WithoutCoordinates_ReturnsNulls(string coordinateFields)
    {
        await LoginAsync(OwnerUid);
        var trip = await CreateTripAsync(Stop(coordinateFields));
        using var response = await SendEmptyAsync(HttpMethod.Get, $"{TripsPath}/{trip.Id}", OwnerUid);
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        using var body = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
        var stop = Assert.Single(body.RootElement.GetProperty("stops").EnumerateArray());
        Assert.Equal(JsonValueKind.Null, stop.GetProperty("latitude").ValueKind);
        Assert.Equal(JsonValueKind.Null, stop.GetProperty("longitude").ValueKind);
    }

    [Fact]
    public async Task PlannedCoordinates_RoundTripOnCreateAndUpdate_ForRetainedAndNewStops()
    {
        await LoginAsync(OwnerUid);
        var trip = await CreateTripAsync(Stop(ValidPair));
        var original = Assert.Single(trip.Stops);
        AssertCoordinates(original, 16.0544, 108.2022);

        var loaded = await GetTripAsync(trip.Id);
        Assert.Equal(original, Assert.Single(loaded.Stops));

        var updated = await UpdateTripAsync(trip.Id,
            Stop("\"latitude\":-90,\"longitude\":180", id: original.Id),
            Stop("\"latitude\":0,\"longitude\":-180", position: 1));
        Assert.Equal(original.Id, updated.Stops[0].Id);
        AssertCoordinates(updated.Stops[0], -90, 180);
        AssertCoordinates(updated.Stops[1], 0, -180);
        var reloaded = await GetTripAsync(trip.Id);
        Assert.Equal(updated.Stops, reloaded.Stops);
    }

    [Fact]
    public async Task Put_OldClientPreservesPairOnRetainedId_NullPairClears_AndFullReplaceStillDeletesOmittedStops()
    {
        await LoginAsync(OwnerUid);
        var trip = await CreateTripAsync(Stop(ValidPair), Stop(ValidPair, position: 1));
        var retainedId = trip.Stops[0].Id;
        var removedId = trip.Stops[1].Id;
        var updated = await UpdateTripAsync(trip.Id,
            Stop(id: retainedId, title: "Edited on an old client"), Stop(position: 1));

        Assert.Equal(retainedId, updated.Stops[0].Id);
        Assert.Equal("Edited on an old client", updated.Stops[0].Title);
        AssertCoordinates(updated.Stops[0], 16.0544, 108.2022);
        Assert.DoesNotContain(updated.Stops, stop => stop.Id == removedId);
        AssertCoordinates(updated.Stops[1], null, null);

        var cleared = await UpdateTripAsync(trip.Id, Stop(NullPair, id: retainedId));
        AssertCoordinates(Assert.Single(cleared.Stops), null, null);
        Assert.Equal(cleared.Stops, (await GetTripAsync(trip.Id)).Stops);
    }

    [Theory]
    [InlineData("\"latitude\":16.0544")]
    [InlineData("\"longitude\":108.2022")]
    [InlineData("\"latitude\":null")]
    [InlineData("\"latitude\":null,\"longitude\":108.2022")]
    [InlineData("\"latitude\":16.0544,\"longitude\":null")]
    [InlineData("\"latitude\":-90.01,\"longitude\":108.2022")]
    [InlineData("\"latitude\":90.01,\"longitude\":108.2022")]
    [InlineData("\"latitude\":16.0544,\"longitude\":-180.01")]
    [InlineData("\"latitude\":16.0544,\"longitude\":180.01")]
    [InlineData("\"latitude\":-0.0,\"longitude\":0")]
    [InlineData("\"latitude\":1e500,\"longitude\":108.2022")]
    [InlineData("\"latitude\":16.0544,\"longitude\":-1e500")]
    [InlineData("\"latitude\":\"NaN\",\"longitude\":108.2022")]
    [InlineData("\"latitude\":16.0544,\"longitude\":\"108.2022\"")]
    public async Task InvalidCoordinates_RejectCreateAndUpdate_WithoutChangingStoredTrip(string coordinateFields)
    {
        await LoginAsync(OwnerUid);
        using var invalidCreate = await SendJsonAsync(HttpMethod.Post, TripsPath, OwnerUid, Trip(Stop(coordinateFields)));
        Assert.Equal(HttpStatusCode.BadRequest, invalidCreate.StatusCode);

        var created = await CreateTripAsync(Stop(ValidPair));
        var original = Assert.Single(created.Stops);
        using var invalidUpdate = await SendJsonAsync(HttpMethod.Put, $"{TripsPath}/{created.Id}", OwnerUid,
            Trip(Stop(coordinateFields, id: original.Id, title: "Should not persist")));
        Assert.Equal(HttpStatusCode.BadRequest, invalidUpdate.StatusCode);
        var reloaded = await GetTripAsync(created.Id);
        Assert.Equal(original, Assert.Single(reloaded.Stops));
    }

    [Fact]
    public async Task PlannedCoordinates_KeepAuthenticationAndCaseSensitiveUidIsolation()
    {
        var payload = Trip(Stop(ValidPair));
        using (var unsynced = await SendJsonAsync(HttpMethod.Post, TripsPath, OwnerUid, payload))
            Assert.Equal(HttpStatusCode.BadRequest, unsynced.StatusCode);

        await LoginAsync(OwnerUid);
        await LoginAsync(CaseVariantUid);
        var trip = await CreateTripAsync(Stop(ValidPair));
        var path = $"{TripsPath}/{trip.Id}";
        using (var anonymous = await Client.GetAsync(path))
            Assert.Equal(HttpStatusCode.Unauthorized, anonymous.StatusCode);
        using (var foreignList = await SendEmptyAsync(HttpMethod.Get, TripsPath, CaseVariantUid))
        {
            Assert.Equal(HttpStatusCode.OK, foreignList.StatusCode);
            Assert.Empty((await foreignList.Content.ReadFromJsonAsync<List<TripSummaryResponse>>())!);
        }
        using (var foreignRead = await SendEmptyAsync(HttpMethod.Get, path, CaseVariantUid))
            Assert.Equal(HttpStatusCode.NotFound, foreignRead.StatusCode);

        var original = Assert.Single(trip.Stops);
        using (var foreignUpdate = await SendJsonAsync(HttpMethod.Put, path, CaseVariantUid, Trip(Stop(NullPair, id: original.Id))))
            Assert.Equal(HttpStatusCode.NotFound, foreignUpdate.StatusCode);
        using (var foreignDelete = await SendEmptyAsync(HttpMethod.Delete, path, CaseVariantUid))
            Assert.Equal(HttpStatusCode.NotFound, foreignDelete.StatusCode);

        // An incoming stop ID isn't a reference to another user's stop.
        using var foreignCreate = await SendJsonAsync(HttpMethod.Post, TripsPath, CaseVariantUid, Trip(Stop(id: original.Id)));
        Assert.Equal(HttpStatusCode.Created, foreignCreate.StatusCode);
        var foreignTrip = (await foreignCreate.Content.ReadFromJsonAsync<TripResponse>())!;
        Assert.Equal(CaseVariantUid, foreignTrip.OwnerUid);
        var foreignStop = Assert.Single(foreignTrip.Stops);
        Assert.NotEqual(original.Id, foreignStop.Id);
        AssertCoordinates(foreignStop, null, null);
        Assert.Equal(original, Assert.Single((await GetTripAsync(trip.Id)).Stops));
    }

    private async Task LoginAsync(string uid)
    {
        using var response = await SendJsonAsync(HttpMethod.Post, "/api/auth/login", uid, "{}");
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }

    private async Task<TripResponse> CreateTripAsync(params string[] stops)
    {
        using var response = await SendJsonAsync(HttpMethod.Post, TripsPath, OwnerUid, Trip(stops));
        Assert.Equal(HttpStatusCode.Created, response.StatusCode);
        return (await response.Content.ReadFromJsonAsync<TripResponse>())!;
    }

    private async Task<TripResponse> GetTripAsync(Guid id)
    {
        using var response = await SendEmptyAsync(HttpMethod.Get, $"{TripsPath}/{id}", OwnerUid);
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        return (await response.Content.ReadFromJsonAsync<TripResponse>())!;
    }

    private async Task<TripResponse> UpdateTripAsync(Guid id, params string[] stops)
    {
        using var response = await SendJsonAsync(HttpMethod.Put, $"{TripsPath}/{id}", OwnerUid, Trip(stops));
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        return (await response.Content.ReadFromJsonAsync<TripResponse>())!;
    }

    private static string Trip(params string[] stops) => $$"""
        {
          "name":"Planned route","destinationId":"da-nang","destinationName":"Da Nang",
          "startDate":"2027-01-10","endDate":"2027-01-12","budget":500000,"people":1,
          "travelType":"solo","interests":["food"],"pace":"balanced",
          "stops":[{{string.Join(",", stops)}}],"expenses":[]
        }
        """;

    private static string Stop(string coordinateFields = "", Guid? id = null, int position = 0, string title = "Stop") => $$"""
        { "id":{{(id.HasValue ? $"\"{id}\"" : "null")}},"position":{{position}},"title":"{{title}}","category":"food",
          "cost":0,"day":0,"time":"09:00","description":"","placeId":"dn-my-khe"{{(coordinateFields.Length == 0 ? "" : "," + coordinateFields)}} }
        """;

    private static void AssertCoordinates(StopResponse stop, double? latitude, double? longitude)
    {
        Assert.Equal(latitude, stop.Latitude);
        Assert.Equal(longitude, stop.Longitude);
    }
}
