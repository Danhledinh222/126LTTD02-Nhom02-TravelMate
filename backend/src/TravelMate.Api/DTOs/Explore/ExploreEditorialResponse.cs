using TravelMate.Api.DTOs.Places;

namespace TravelMate.Api.DTOs.Explore;

public sealed record ExploreEditorialResponse(
    ExploreCollectionResponse? Collection,
    IReadOnlyList<PlaceResponse> Trending,
    IReadOnlyList<ExploreExperienceResponse> Experiences);

public sealed record ExploreCollectionResponse(
    string Title,
    string Description,
    string ImageUrl,
    IReadOnlyList<PlaceResponse> Places);

public sealed record ExploreExperienceResponse(string Title, PlaceResponse Place);

public sealed record ExploreMoodResponse(
    string Mood,
    string Title,
    string Description,
    IReadOnlyList<ExploreExperienceResponse> Experiences);
