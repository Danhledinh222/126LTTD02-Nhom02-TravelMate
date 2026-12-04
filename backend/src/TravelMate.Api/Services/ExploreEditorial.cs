using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Explore;
using TravelMate.Api.DTOs.Places;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

internal static class ExploreEditorial
{
    private sealed record CollectionPick(string Title, string Description, string[] PlaceIds);
    private sealed record MoodStop(string PlaceId, string Title);
    private sealed record MoodPick(string Mood, string Title, string Description, MoodStop[] Stops);

    // Editorial ordering and copy belong here. References are verified catalog keys,
    // not fallback destinations: public details, membership and photos come only from SQL.
    private static readonly CollectionPick[] Collections =
    [
        new("Miền Trung vào mùa dịu dàng", "Dạo một vòng Đà Nẵng qua những điểm dừng mang dấu ấn miền Trung.",
            ["cham", "ngu_hanh_son", "my_khe", "cho_han"]),
        new("Một thoáng Hà Nội", "Tìm những khoảng lặng và dấu tích xưa giữa lòng thủ đô.",
            ["hoan_kiem", "van_mieu", "ho_tay"]),
        new("Ghé miền sông nước", "Khám phá nhịp sống bên dòng sông và những nét văn hóa của Cần Thơ.",
            ["ben_ninh_kieu", "cho_noi_cai_rang", "nha_co_binh_thuy"]),
        new("Theo dấu thương cảng Hội An", "Từ mái Chùa Cầu đến những món gốm từng theo tàu buôn ghé Hội An.",
            ["chua_cau_hoi_an", "bao_tang_gom_su_mau_dich", "hoi_quan_phuc_kien", "cho_hoi_an"]),
        new("Đà Lạt giữa hai mặt hồ", "Ghé hồ Xuân Hương, ga Đà Lạt rồi đổi không khí bên hồ Tuyền Lâm.",
            ["ho_xuan_huong_da_lat", "ga_da_lat", "ho_tuyen_lam"]),
        new("Nha Trang từ tháp xuống biển", "Xem kiến trúc Chăm, ghé Hòn Chồng và đi bộ dọc bãi biển thành phố.",
            ["thap_ba_po_nagar", "hon_chong_nha_trang", "bai_bien_nha_trang"]),
        new("Một vòng đảo Phú Quốc", "Kết hợp bờ biển, ghềnh đá ở Dinh Cậu và đường dạo ở Suối Tranh.",
            ["dinh_cau_phu_quoc", "bai_sao", "suoi_tranh"]),
        new("Từ phố núi đến bản Sa Pa", "Bắt đầu ở nhà thờ đá, rồi khám phá Cát Cát và Tả Van.",
            ["nha_tho_da_sa_pa", "ban_cat_cat", "ban_ta_van"])
    ];
    private static readonly MoodPick[] Moods =
    [
        new("relax", "Một ngày thong thả ở Hà Nội",
            "Không cần đi thật nhiều: chọn một đoạn ven hồ để tản bộ, ghé sân chùa rồi dành buổi chiều ngắm mặt nước.",
            [new("hoan_kiem", "Tản bộ quanh hồ buổi sáng"), new("chua_mot_cot", "Dừng chân bên đài sen"),
             new("ho_tay", "Ngồi ngắm chiều xuống bên Hồ Tây")]),
        new("friends", "Hẹn nhau từ biển đến chợ đêm Đà Nẵng",
            "Hẹn cả nhóm bên bờ biển, tìm một góc chụp chung ven sông rồi chia nhau vài món ăn vặt khi phố lên đèn.",
            [new("my_khe", "Gặp nhau trên bãi cát"), new("cau_rong", "Chụp ảnh cả nhóm bên sông Hàn"),
             new("cho_dem", "Chia nhau món ăn vặt ở chợ đêm")]),
        new("escape", "Rời phố núi, theo đường đèo Sa Pa",
            "Bắt đầu ở quảng trường rồi theo đường ra khỏi thị trấn. Dừng nghe tiếng thác trước khi ngắm dãy Hoàng Liên Sơn từ đèo.",
            [new("nha_tho_da_sa_pa", "Khởi hành từ quảng trường phố núi"), new("thac_bac_sa_pa", "Dừng bên thác giữa sườn núi"),
             new("deo_o_quy_ho", "Nhìn lại thung lũng từ đường đèo")]),
        new("food", "Một vòng nếm vị Cần Thơ",
            "Theo nông sản từ ghe chợ nổi đến bàn ăn miền Tây. Chọn món bánh giòn ăn kèm rau vườn hoặc tự cuốn một phần nem nướng.",
            [new("cho_noi_cai_rang", "Xem ghe hàng chở nông sản"), new("banh_xeo_7_toi", "Thử bánh xèo với rau vườn"),
             new("nem_nuong_thanh_van", "Cuốn nem nướng chấm tương")])
    ];

    private static readonly string[] TrendingIds =
        ["my_khe", "hoan_kiem", "son_tra", "cho_noi_cai_rang", "van_mieu", "ben_ninh_kieu",
         "chua_cau_hoi_an", "bai_an_bang", "ho_tuyen_lam", "ga_da_lat", "thap_ba_po_nagar", "hon_chong_nha_trang",
         "bai_sao", "dinh_cau_phu_quoc", "fansipan", "ban_ta_van"];
    private static readonly (string PlaceId, string Title)[] Experiences =
    [
        ("cham", "Tìm hiểu nghệ thuật điêu khắc Chăm"),
        ("my_khe", "Đón bình minh bên biển Mỹ Khê"),
        ("cho_han", "Khám phá đặc sản ở Chợ Hàn"),
        ("non_nuoc", "Dạo biển Non Nước"),
        ("mi_quang_1a", "Thưởng thức mì Quảng"),
        ("van_mieu", "Ghé thăm Văn Miếu"),
        ("hoan_kiem", "Dạo quanh hồ Hoàn Kiếm"),
        ("cho_noi_cai_rang", "Tìm hiểu văn hóa chợ nổi"),
        ("nha_co_binh_thuy", "Ngắm kiến trúc nhà cổ Bình Thủy"),
        ("son_tra", "Ngắm biển từ bán đảo Sơn Trà"),
        ("ba_vi", "Dạo bước giữa rừng Ba Vì"),
        ("ben_ninh_kieu", "Dạo bến sông Ninh Kiều"),
        ("pho_gia_truyen_bat_dan", "Thưởng thức phở Bát Đàn"),
        ("banh_xeo_7_toi", "Nếm thử bánh xèo miền Tây"),
        ("chua_cau_hoi_an", "Ngắm mái ngói Chùa Cầu"),
        ("bao_tang_gom_su_mau_dich", "Tìm hiểu gốm của thương cảng Hội An"),
        ("bai_an_bang", "Đi dạo trên bãi An Bàng"),
        ("ho_xuan_huong_da_lat", "Đi bộ ven hồ Xuân Hương"),
        ("ga_da_lat", "Ngắm kiến trúc ga Đà Lạt"),
        ("ho_tuyen_lam", "Đổi không khí bên hồ Tuyền Lâm"),
        ("thap_ba_po_nagar", "Tìm hiểu kiến trúc tháp Chăm"),
        ("hon_chong_nha_trang", "Ngắm biển từ bãi đá Hòn Chồng"),
        ("bai_bien_nha_trang", "Dạo dọc bờ biển Nha Trang"),
        ("dinh_cau_phu_quoc", "Ngắm biển từ Dinh Cậu"),
        ("bai_sao", "Đi dạo bên bờ cát Bãi Sao"),
        ("suoi_tranh", "Đi bộ theo lối ven Suối Tranh"),
        ("nha_tho_da_sa_pa", "Ngắm mặt tiền nhà thờ đá Sa Pa"),
        ("ban_cat_cat", "Dạo quanh bản Cát Cát"),
        ("ban_ta_van", "Ngắm ruộng bậc thang ở Tả Van")
    ];
    private static readonly string[] ReferencedIds = Collections.SelectMany(c => c.PlaceIds)
        .Concat(TrendingIds).Concat(Experiences.Select(e => e.PlaceId)).Distinct(StringComparer.Ordinal).ToArray();

    public static async Task<ExploreMoodResponse?> LoadMoodAsync(TravelMateDbContext db, string mood, CancellationToken cancellationToken)
    {
        var pick = Moods.FirstOrDefault(m => m.Mood == mood);
        if (pick is null) return null;
        var places = await LoadPlacesAsync(db, pick.Stops.Select(s => s.PlaceId).ToArray(), null, null, cancellationToken);
        var stops = pick.Stops.Where(s => places.ContainsKey(s.PlaceId))
            .Select(s => new ExploreExperienceResponse(s.Title, places[s.PlaceId])).ToArray();
        return new ExploreMoodResponse(pick.Mood, pick.Title, pick.Description, stops);
    }

    private static async Task<Dictionary<string, PlaceResponse>> LoadPlacesAsync(TravelMateDbContext db, string[] placeIds,
        string? regionId, string? category, CancellationToken cancellationToken)
    {
        // One bounded primary-key lookup; no upstream APIs, per-card queries, or cached
        // links that can outlive a catalog hide/delete. Only project public response fields.
        var query = db.ActivePlaces.AsNoTracking()
            .Where(p => placeIds.Contains(p.Id) && p.VerifiedOn != default(DateOnly));
        if (!string.IsNullOrWhiteSpace(regionId))
            query = query.Where(p => p.RegionId == regionId.Trim());
        if (!string.IsNullOrWhiteSpace(category))
            query = query.Where(p => p.Category == category.Trim());
        var rows = await query.Select(p => new PlaceResponse(p.Id, p.Name, p.Description, p.Category,
            p.RegionId, p.RegionName, p.CountryCode, p.Latitude, p.Longitude, p.SourceUrl, p.VerifiedOn,
            p.ImageUrl, p.ImageSourceUrl, p.ImageCredit, p.ImageLicense, null) { CategoryName = p.CategoryEntry.Name }).ToListAsync(cancellationToken);
        return rows.Where(p => TripRequestValidator.IsValidPublicHttpsUrl(p.SourceUrl) &&
                p.Latitude is >= -90 and <= 90 && p.Longitude is >= -180 and <= 180)
            .ToDictionary(p => p.Id, p => p with
            {
                ImageUrl = SafeUrl(p.ImageUrl), ImageSourceUrl = SafeUrl(p.ImageSourceUrl)
            }, StringComparer.Ordinal);
    }

    public static async Task<ExploreEditorialResponse> LoadAsync(TravelMateDbContext db, string? regionId, string? category, CancellationToken cancellationToken)
    {
        var places = await LoadPlacesAsync(db, ReferencedIds, regionId, category, cancellationToken);
        PlaceResponse[] Resolve(string[] ids) => ids.Where(places.ContainsKey).Select(id => places[id]).ToArray();
        ExploreCollectionResponse? collection = null;
        foreach (var pick in Collections)
        {
            var members = Resolve(pick.PlaceIds);
            if (members.Select(p => p.ImageUrl).FirstOrDefault(url => url is not null) is not { } cover) continue;
            collection = new ExploreCollectionResponse(pick.Title, pick.Description, cover, members);
            break;
        }
        var experiences = Experiences.Where(e => places.ContainsKey(e.PlaceId)).Take(3)
            .Select(e => new ExploreExperienceResponse(e.Title, places[e.PlaceId])).ToArray();
        return new ExploreEditorialResponse(collection, Resolve(TrendingIds).Take(4).ToArray(), experiences);
    }

    private static string? SafeUrl(string? url) => url is not null && TripRequestValidator.IsValidPublicHttpsUrl(url) ? url : null;
}
