# TravelMate - Ứng Dụng Khám Phá & Lập Kế Hoạch Du Lịch Cá Nhân

[![Android](https://img.shields.io/badge/Platform-Android%20(API%2024--37)-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Language-Kotlin-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Gradle](https://img.shields.io/badge/Gradle-9.5-02303A?logo=gradle&logoColor=white)](https://gradle.org/)
[![Status](https://img.shields.io/badge/Status-Ho%C3%A0n%20th%C3%A0nh%20v1.0-0D7A70)](https://github.com/Danhledinh222/126LTTD02-Nhom02-TravelMate)

**TravelMate** là ứng dụng di động Android hỗ trợ người dùng khám phá điểm đến du lịch tại Việt Nam, lập lịch trình thông minh (bằng AI hoặc thủ công), quản lý chi tiêu thực tế, theo dõi thời tiết thời gian thực và lưu giữ nhật ký hành trình cá nhân.

---

## 📌 Thông Tin Đề Tài & Nhóm Thực Hiện

- **Môn học:** Lập trình trên thiết bị di động
- **Lớp học phần:** 126LTTD02
- **Nhóm thực hiện:** Nhóm 02
- **Thành viên nhóm:**
  - **Lê Đình Danh** – MSSV: `2415053122308`
  - **Ngô Thanh Nguyên** – MSSV: `2415053122330`
- **Repository GitHub:** [126LTTD02-Nhom02-TravelMate](https://github.com/Danhledinh222/126LTTD02-Nhom02-TravelMate)

---

## 🚀 Các Phân Hệ Tính Năng Chính

Ứng dụng được thiết kế theo luồng trải nghiệm người dùng liền mạch gồm 12 phân hệ:

1. **Khởi động & Xác thực (`ui/onboarding-auth`):**
   - Giới thiệu ứng dụng với bộ artwork du lịch trực quan và thanh chỉ báo trang.
   - Đăng ký, đăng nhập và quên mật khẩu với Firebase. Bộ dữ liệu minh họa không tạo tài khoản có thể đăng nhập hoặc chuyến đi cho người dùng.
2. **Trang chủ (`ui/home`):**
   - Lời chào cá nhân hóa, thanh tìm kiếm nhanh điểm đến.
   - Thẻ dự báo thời tiết nhanh, danh sách điểm đến nổi bật và hành trình đang lên kế hoạch.
3. **Khám phá Điểm đến (`ui/explore`):**
   - Danh mục địa điểm đã xác minh, có nguồn tham khảo; tìm kiếm tiếng Việt có dấu hoặc không dấu, lọc theo khu vực và nhóm Biển, Thiên nhiên, Ẩm thực, Văn hóa.
   - Xem toàn quốc hoặc chọn khu vực thủ công. Trang chủ hỏi một lần theo tài khoản; chỉ khi chọn **Có** mới dùng hoặc xin quyền vị trí gần đúng. Không theo dõi nền hay lưu lịch sử GPS.
4. **Chi tiết Điểm đến & Đánh giá (`ui/destination-review`):**
   - Xem ảnh, nguồn xác minh, vị trí, thời tiết, thời điểm và thời lượng tham quan gợi ý, chi phí dự kiến.
   - Xem và đăng đánh giá cộng đồng qua API; lưu địa điểm yêu thích hoặc thêm vào chuyến đi. Đánh giá riêng lưu trên thiết bị không được đưa lên cộng đồng.
5. **Bản đồ Du lịch Tương tác (`ui/map`):**
   - Tích hợp Google Maps SDK hiển thị tọa độ các điểm đến với marker tùy chỉnh theo danh mục.
   - Thẻ xem nhanh thông tin khi chạm marker và dẫn hướng chi tiết.
6. **Lập Kế hoạch Du lịch Thông minh (`ui/trip-planner`):**
   - **Lập lịch trình:** Chọn khu vực từ danh mục thật, ngày đi, số người, ngân sách, nhịp độ và sở thích. Gemini trên backend chỉ chọn từ các địa điểm đã xác minh; sở thích dùng để ưu tiên, không loại hết các nhóm khác. Khi Gemini chưa sẵn sàng hoặc trả đề xuất không hợp lệ, backend có thể xếp **bản nháp từ danh mục thật**, được Android ghi rõ là không dùng đề xuất AI. Ngày chưa có điểm dừng được để trống để chỉnh sửa, không lặp hoặc dựng địa điểm giả. Xem trước và chỉnh sửa trước khi bấm lưu; nếu không còn địa điểm hợp lệ thì báo lỗi, không có lịch trình mẫu thay thế.
   - **Tạo lịch trình thủ công:** Chọn ngày trực quan với lưới lịch 7 cột tự co giãn, tìm kiếm và chọn điểm dừng với thẻ ảnh lớn (176dp) hiện đại, tự động phân bổ đều vào các ngày.
7. **Chi tiết Chuyến đi & Quản lý Chi phí (`ui/trip-planner`):**
   - Xem lịch trình theo ngày. Mỗi lượt ghé phải được xác nhận; kết thúc chuyến đi không tự đánh dấu các điểm còn lại.
   - Tọa độ lưu cùng điểm dừng là vị trí địa điểm trong lịch trình, không phải vị trí máy hoặc lịch sử GPS. Nếu không xác định được tọa độ, ứng dụng không gán vị trí theo tên địa điểm.
   - Quản lý chi tiêu thực tế, theo dõi ngân sách còn lại/vượt định mức kèm tỷ lệ trực quan.
8. **Nhật ký Hành trình (`ui/journal`):**
   - Hoàn tất chuyến đi sẽ mở ngay nhật ký. Tuyến Google Maps tương tác chỉ nối các lượt ghé đã xác nhận và có tọa độ hợp lệ; ảnh và ghi chú gắn với từng lượt ghé, kể cả khi quay lại cùng một địa điểm.
9. **Dự báo Thời tiết Trực tuyến (`ui/weather`):**
   - Tích hợp OpenWeatherMap API cập nhật nhiệt độ, tình trạng thời tiết hiện tại và dự báo theo ngày cho từng điểm đến.
   - Cơ chế bộ nhớ đệm (Cache) thông minh giúp xem lại thông tin ngay cả khi mất mạng.
10. **Hồ sơ Cá nhân & Bộ sưu tập (`ui/profile`):**
    - Quản lý thông tin cá nhân, avatar, danh sách địa điểm yêu thích và thống kê chuyến đi đã hoàn thành.
11. **Cổng Quản trị Viên (`ui/admin`):**
    - Mục **Quản trị TravelMate** chỉ xuất hiện trong tab **Cá nhân** khi tài khoản Firebase có vai trò `admin` do backend trả về. Tài khoản không có quyền Admin không thấy mục này và không thể mở trực tiếp các màn hình quản trị.
12. **Giao diện & Thành phần Dùng chung (`ui/common` & `ui/app-shell`):**
    - Hệ thống bảng màu chuẩn (`Teal #0D7A70`, `Coral #C04B22`, `Pale #F4F7F6`, `Ink #1A2E2B`).
    - Nút bấm và vùng chạm đạt chuẩn tiếp cận Android (tối thiểu 48×48dp).

---

## 🛠 Kiến Trúc Kỹ Thuật & Công Nghệ

- **Nền tảng:** Android Native
- **Ngôn ngữ:** Kotlin
- **Build System:** Gradle 9.5 (Kotlin DSL `build.gradle.kts` + Version Catalogs `libs.versions.toml`)
- **SDK Targets:** `minSdk = 24` (Android 7.0 Nougat), `targetSdk = 37`, `compileSdk = 37`
- **UI Architecture:** Programmatic UI & Material Design Tokens (ViewBinding, Kotlin DSL Layout Builder thuần túy, không phụ thuộc thư viện layout bên ngoài cồng kềnh, tối ưu hiệu năng render mượt mà).
- **Lưu trữ & đồng bộ dữ liệu:**
  - **Local (Android):** Room (`TravelMateDatabase` phân tách theo UID Firebase) và bộ nhớ đệm/tài nguyên cục bộ.
  - **Backend & Database:** ASP.NET Core 10 Web API tổ chức theo lớp (`Controllers`, `Services`, `Data`, `Entities`, `DTOs`, `Middleware`, `Validation`, `Helpers`), Entity Framework Core 10, SQL Server (`TravelMateDb`).
- **Xác thực, Hồ sơ & Lưu trữ ảnh:**
  - Firebase Authentication (Email/Password & Google Sign-In qua Credential Manager), xác thực JWT Bearer bằng khóa công khai Google JWKS cho project `travelmate-5e48c`.
  - Đồng bộ hồ sơ người dùng (`POST /api/auth/login`, `GET /api/auth/me`, `PUT /api/auth/me`): giữ nguyên tên, nơi sinh sống và ảnh đại diện đã lưu khi đăng nhập lại; không tự dùng ảnh hồ sơ Google làm avatar mặc định (hiển thị `ic_default_avatar` khi người dùng chưa chọn ảnh). Khi chỉ sửa tên/nơi sinh sống trên Android, ứng dụng không gửi lại `avatarUrl` từ cache.
  - Cloudinary (`POST /api/media/images`, `DELETE /api/media/images`) lưu tệp ảnh thực tế; SQL Server chỉ lưu URL HTTPS (`Users.AvatarUrl`, `Trips.CoverImageUrl`, `TripStops.ImageUrl`). Khi thay/xóa ảnh đại diện hoặc cập nhật/xóa chuyến đi, backend tự kiểm tra tham chiếu trên toàn bộ bảng và dọn best-effort các ảnh Cloudinary thuộc quyền sở hữu người dùng không còn được sử dụng (`DELETE /api/media/images` trả `409 Conflict` nếu ảnh vẫn đang được tham chiếu).
- **Dịch vụ mạng & API bên thứ ba:**
  - Google Play Services Maps (`com.google.android.gms:play-services-maps:19.0.0`)
  - OpenWeatherMap Current & Forecast 2.5 REST API thông qua proxy backend (`POST /api/weather/current`, `POST /api/weather/forecast`) — không nhúng khóa OpenWeather trong APK.
- **Testing Frameworks:**
  - JUnit 4, AndroidX Test Core & Ext JUnit, Espresso Core, Room Testing.

---

## 📂 Cấu Trúc Monorepo

- `frontend/` — Ứng dụng Android (Kotlin + Room + ViewBinding + Firebase Auth)
- `backend/` — ASP.NET Core 10 Web API + EF Core 10 + SQL Server + Swagger + Cloudinary

---

## 💻 Hướng Dẫn Cài Đặt & Chạy Ứng Dụng

### Phần 1: Backend API (`backend/`)

#### 1. Yêu cầu môi trường
- **.NET SDK:** .NET 10.0+
- **Database:** SQL Server cục bộ tại `localhost`, dùng Windows Authentication.

#### 2. Cấu hình cục bộ (không commit bí mật)
- Mặc định `backend/src/TravelMate.Api/appsettings.json` kết nối `localhost` / `TravelMateDb` và xác thực Firebase ID token cho `Firebase:ProjectId = "travelmate-5e48c"`.
- Để dùng tính năng thời tiết trực tuyến (`POST /api/weather/current`, `POST /api/weather/forecast`) và tải/xóa ảnh thật qua Cloudinary, cấu hình khóa bí mật trên backend qua **User Secrets** hoặc biến môi trường (không đưa vào Git hay APK Android):
```powershell
dotnet user-secrets set "OpenWeather:ApiKey" "<your-openweather-api-key>" --project backend/src/TravelMate.Api
dotnet user-secrets set "Cloudinary:CloudName" "<your-cloud-name>" --project backend/src/TravelMate.Api
dotnet user-secrets set "Cloudinary:ApiKey" "<your-api-key>" --project backend/src/TravelMate.Api
dotnet user-secrets set "Cloudinary:ApiSecret" "<your-api-secret>" --project backend/src/TravelMate.Api
```
Các lệnh trên chạy từ thư mục gốc. Có thể dùng biến môi trường `OpenWeather__ApiKey`, `Cloudinary__CloudName`, `Cloudinary__ApiKey` và `Cloudinary__ApiSecret` thay cho User Secrets. Giữ đúng Cloudinary cloud `kcjavcwx`.

**Quản trị:** Dashboard và danh mục dùng SQL Server. Mỗi yêu cầu `/api/admin/*` đều kiểm tra UID trong token và hồ sơ SQL: chỉ đúng vai trò `admin` và chưa bị khóa mới được truy cập. Tạo/sửa/ẩn/khôi phục địa điểm dùng cùng bảng `Places` với Khám phá và Gemini. Sửa hoặc ẩn/khôi phục cần `version` mới nhất; gặp `409` thì tải lại, không gửi đè. Ẩn không xóa điểm dừng đã lưu. Đánh giá cá nhân trên thiết bị không được đưa lên hệ thống quản trị.

**Tạo tài khoản Firebase thật:** `POST /api/admin/users` nhận email, mật khẩu khởi tạo, họ tên và vai trò `user` hoặc `admin`. Backend tạo danh tính với `EmailVerified=true`, sau đó ghi UID và vai trò vào SQL. Admin phải kiểm tra chủ sở hữu email qua kênh riêng; ứng dụng không gửi thư xác minh thay cho bước này. Các API đọc và xác thực token không cần credential quản trị. Riêng tính năng tạo tài khoản cần **Application Default Credentials (ADC)** cho dự án `travelmate-5e48c`, có quyền tạo, đọc và xóa tài khoản Firebase Auth. Ưu tiên workload identity trên máy chủ; nếu phát triển bằng tệp service account, để **ngoài repo** và đặt `GOOGLE_APPLICATION_CREDENTIALS` trỏ đến đường dẫn tệp **chỉ cho tiến trình backend**. Không gửi nội dung tệp qua chat, không dùng trong APK. Thiếu quyền/ADC thì API không tạo tài khoản SQL thay thế.

Backend chỉ hoàn tác danh tính Firebase vừa tạo nếu xác nhận SQL không lưu được hồ sơ mới và kiểm tra lại thấy UID đó chưa có trong SQL. Nếu người dùng đã kịp đăng nhập lần đầu, backend giữ cả danh tính Firebase lẫn hồ sơ SQL, không tự nâng quyền. Trường hợp này, hoặc khi chưa rõ kết quả tạo/commit/hoàn tác, API trả `503` với `code=provisioning_recovery_required` và `recoveryId`. Người vận hành đối chiếu UID này trong Firebase và SQL **trước khi thử lại**; không xóa tài khoản chỉ vì email trùng.

Kiểm thử Admin live từ thư mục gốc, với dữ liệu SQL cô lập:

```powershell
# Token Firebase thật: kiểm tra phân quyền, xuất bản / sửa / ẩn / khôi phục và đọc công khai
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-admin-wave1-live.ps1 -VerifyPlaces
# Chỉ chạy khi được phép tạo/xóa tài khoản thử trong travelmate-5e48c. Truyền đường dẫn, không truyền nội dung JSON.
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-admin-wave1-live.ps1 -VerifyProvisioning -GoogleApplicationCredentials 'C:\approved\test-service-account.json'
```

Hai chế độ độc lập: `-VerifyPlaces` không chứng minh SDK tạo tài khoản; `-VerifyProvisioning` kiểm tra đăng nhập tài khoản mới, `emailVerified`, vai trò SQL, xung đột email và hoàn tác khi SQL lỗi. Thiếu credential được chỉ định, preflight dừng **trước** khi tạo tài khoản. Để triển khai danh mục, xem [quy tắc import và bảo vệ chỉnh sửa của Admin](backend/catalog/README.md).

- Hai API thời tiết cho phép khách truy cập. Gửi `{"placeId":"<mã địa điểm danh mục>"}` hoặc `{"latitude":16.0544,"longitude":108.2022}` cho điểm dừng/điểm nhập tay, không gửi cả hai. Android không gửi token, thông tin tài khoản hay GPS thiết bị trong yêu cầu thời tiết. Khi backend không kết nối được với OpenWeather, ứng dụng chỉ hiển thị cache thật còn hạn (có đánh dấu nếu đã cũ) hoặc báo lỗi; không dùng dữ liệu giả.
- Nếu đã phát hành APK có nhúng khóa OpenWeather trước đây, hãy thu hồi và thay khóa đó. Khi công khai backend, nên đặt giới hạn lưu lượng cho hai API này ở cổng vào để bảo vệ hạn mức OpenWeather.

**Gemini chỉ chạy trên backend.** Nếu khóa từng được chia sẻ, hãy thu hồi nó và tạo khóa mới, giới hạn API ở **Generative Language API**. Từ thư mục gốc, chạy `powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/set-gemini-key.ps1`, nhập khóa ở lời nhắc ẩn rồi khởi động lại API ở môi trường Development. Script đặt `Gemini:ApiKey` trong .NET User Secrets của tài khoản hiện tại (ngoài repo, không mã hóa). Khi triển khai, cấp `Gemini__ApiKey` từ secret manager của máy chủ. **Không** đặt khóa Gemini trong `frontend/local.properties`, `BuildConfig`, Git hoặc tin nhắn. Model mặc định `gemini-2.5-flash`; backend cũng chấp nhận `gemini-2.5-flash-lite` và `gemini-3.5-flash-lite` qua `Gemini:Model`. Nếu Google không mở model 2.5 cho dự án mới, đặt `Gemini:Model` thành `gemini-3.5-flash-lite` trong User Secrets; không cần sửa APK.

`POST /api/planner/generate` không cần token và không lưu chuyến đi. Ví dụ yêu cầu: `{"regionId":"ha_noi","days":2,"people":2,"budget":2500000,"pace":"balanced","interests":["culture"]}`. Backend chỉ gửi tùy chọn và danh sách ứng viên (ID, tên, danh mục) cho Gemini, không gửi UID, email hay tọa độ. Sở thích ưu tiên thứ tự ứng viên, không phải bộ lọc bắt buộc.

Phản hồi `200` có dạng `{source:"gemini"|"catalog",stops:[{day,time,place}],openDays:[...]}`. Ngày tính từ 0; `openDays` là đúng danh sách các ngày chưa có điểm dừng, theo thứ tự tăng dần. `place` chứa thông tin địa điểm từ danh mục đang hiển thị và đã xác minh, không phải tên hay mô tả do AI tự tạo; các trường gợi ý tham quan/ngân sách chi tiết không bắt buộc có trong phản hồi Planner.

- `source="gemini"`: đề xuất AI đã qua kiểm tra ID, ngày/giờ, số điểm và độ phủ ngày, rồi được đối chiếu lại với danh mục hiện tại.
- `source="catalog"`: xếp bản nháp từ địa điểm thật theo nhịp độ và sở thích, không dùng đề xuất AI. Áp dụng khi Gemini lỗi `502/503/504`, thiếu cấu hình hợp lệ, đề xuất không hợp lệ hoặc cần phủ hơn 24 ngày có địa điểm. Trường hợp cuối chỉ bỏ qua Gemini khi cả số ngày và số ứng viên hợp lệ đều lớn hơn 24; chuyến đi 30 ngày nhưng chỉ có 2 địa điểm vẫn có thể gọi Gemini. Đây không phải lịch trình mẫu; không tự lưu và không nhân bản địa điểm để lấp ngày trống.
- `400`: đầu vào không hợp lệ hoặc mã vùng không có địa điểm đang hiển thị lúc bắt đầu (kể cả vùng đã ẩn toàn bộ). `422`: vùng còn hiển thị nhưng không có địa điểm đủ điều kiện, hoặc không còn ứng viên hợp lệ sau khi chờ Gemini. Không khớp sở thích đơn thuần không gây `422` nếu vùng còn ứng viên khác.
- `429`: API bị giới hạn lưu lượng; không chuyển sang bản nháp thành công. Hủy yêu cầu từ phía người gọi phải hủy xử lý, không biến thành cơ chế thay thế. Lỗi SQL/nội bộ cũng không được coi là lỗi provider để che bằng bản nháp.

Lỗi `502/503/504` vẫn được phân loại bên trong `GeminiClient`, nhưng API Planner dùng bản nháp danh mục khi còn ứng viên hợp lệ thay vì trả nguyên các lỗi provider đó. Timeout của provider vẫn phải hủy yêu cầu gửi đi. Mỗi tiến trình API cho phép tối đa 10 yêu cầu liên tiếp, bổ sung 1 lượt mỗi 6 giây, không xếp hàng. Khi triển khai nhiều bản sao, đặt thêm hạn mức dùng chung ở cổng API.

Kiểm thử tự động cục bộ không cần API đang chạy hay database SQL Server thật:

```powershell
# Từ thư mục gốc; bộ integration test dùng SQLite in-memory và transport/provider giả lập.
dotnet test backend/TravelMate.sln --no-restore

# Từ thư mục frontend; unit test JVM dùng dữ liệu giả lập và HTTP loopback cục bộ, không kết nối thiết bị.
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline
```

Cần khôi phục dependency từ trước để dùng `--no-restore`/`--offline`; nếu máy mới thiếu gói, restore dependency riêng trước. Các lệnh này không chứng minh đăng nhập Firebase thật hoặc giao diện Android end-to-end; không chạy `connectedAndroidTest` hay script live trong lượt kiểm thử cục bộ. Không cung cấp service-account/ADC hay mật khẩu tài khoản thật cho test. Test Planner kiểm tra cả đề xuất Gemini và bản nháp danh mục, lỗi/hủy yêu cầu, dữ liệu riêng tư và việc không lưu chuyến đi.

Để kiểm tra **Gemini thật** sau khi đặt khóa mới và khởi động API cục bộ, có thể chạy `powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-planner.ps1` từ thư mục gốc sau khi được phép. Script gọi Planner một lần (có thể dùng hạn mức), đối chiếu từng điểm với API danh mục và không lưu chuyến đi. Phản hồi `200` chỉ chứng minh Gemini hoạt động nếu `source="gemini"`; `source="catalog"` chứng minh cơ chế bản nháp danh mục, không phải Gemini live.

#### 3. Khởi tạo Database & Chạy API với Swagger
```powershell
cd backend

# Thiết lập lần đầu: xác nhận localhost / TravelMateDb và sao lưu trước khi nạp.
# Nếu máy mới chưa có TravelMateDb, tạo một database rỗng tên đó trên SQL Server cục bộ.
dotnet tool restore
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/import-places.ps1 -InitializeOfficial -DryRun
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/import-places.ps1 -InitializeOfficial

# Dùng profile http cho Android Debug chạy trên máy ảo.
dotnet run --project src/TravelMate.Api --launch-profile http
```
- `-InitializeOfficial` cập nhật schema cần thiết và nạp phần dữ liệu còn thiếu trong cùng một giao dịch. Lệnh dùng duy nhất `localhost` / `TravelMateDb`; không chép database Demo. Chế độ `-DryRun` kết nối đúng database đó nhưng hoàn tác toàn bộ giao dịch.
- Bộ dữ liệu ban đầu gồm địa điểm và 157 đánh giá từ 12 tác giả có nhãn **minh họa**. Các tác giả chỉ là hồ sơ hiển thị trong SQL, không đăng nhập được. Đăng nhập và quyền Admin vẫn dùng tài khoản Firebase và hồ sơ SQL đã được cấp quyền.
- Sau khi thiết lập, chỉ cần chạy profile **http** trong Visual Studio rồi **app (Debug)** trong Android Studio; không nhập lại dữ liệu khi khởi động. Lệnh nhập đánh giá mẫu chỉ áp dụng một lần để không khôi phục bài đã gỡ.
- Mở **Swagger UI** tại `http://localhost:5118/swagger/index.html`. Profile **https** cũng có sẵn nếu cần.
- OpenAPI spec JSON: `/swagger/v1/swagger.json`.
- Để test cục bộ không có Firebase ID token thật (chỉ dùng trong Development trên loopback), có thể chạy tạm với `Firebase__ProjectId=""` và `Firebase__AllowDevAuth=true` rồi truyền header `X-Dev-Uid`.

---

### Phần 2: Android (`frontend/`)

#### 1. Yêu cầu môi trường
- **Android Studio:** Phiên bản Android Studio Ladybug / 2024.x trở lên
- **JDK:** Java 17 trở lên (Android Studio JBR)
- **Thiết bị:** Máy ảo Android Emulator (API 24–37) hoặc thiết bị thật chạy Android 7.0+.

#### 2. Cấu hình API Keys & Firebase Client
Tạo tệp `frontend/local.properties` (tham khảo `frontend/local.properties.example`, không commit tệp này):
```properties
sdk.dir=D:\\adrstudiosdk
MAPS_API_KEY=AIzaSy_YOUR_GOOGLE_MAPS_API_KEY_HERE

# Emulator Android gọi về host qua 10.0.2.2 (chỉ bản Debug cho phép HTTP loopback; bản Release bắt buộc HTTPS)
TRAVELMATE_API_BASE_URL=http://10.0.2.2:5118

# Cấu hình Firebase Android cho package com.example.travelmate
# Hoặc đặt tệp frontend/app/google-services.json trực tiếp (đã nằm trong .gitignore)
FIREBASE_PROJECT_ID=travelmate-5e48c
FIREBASE_API_KEY=YOUR_FIREBASE_ANDROID_API_KEY
FIREBASE_APP_ID=YOUR_FIREBASE_ANDROID_APP_ID
GOOGLE_WEB_CLIENT_ID=YOUR_GOOGLE_WEB_CLIENT_ID
```
Khi có `frontend/app/google-services.json`, plugin `com.google.gms.google-services` được tự động áp dụng. Không cần lặp lại các khóa Firebase trong `local.properties` nếu tệp JSON đã có đủ cấu hình. Trên Firebase Console, bật **Email/Password** và **Google**, rồi đăng ký SHA-1 của bản debug (`.\gradlew.bat :app:signingReport`). Tải lại `google-services.json` sau khi thay đổi cấu hình Google Sign-In.

#### 3. Lệnh Build & Chạy qua Terminal / PowerShell (trong `frontend/`)
```powershell
cd frontend

# 1. Biên dịch bản cài đặt APK Debug
.\gradlew.bat assembleDebug

# 2. Chạy Unit Tests
.\gradlew.bat testDebugUnitTest

# 3. Kiểm tra Lint và ranh giới Android/backend trong APK vừa build
.\gradlew.bat lintDebug
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-weather-apk.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-planner-apk.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-admin-apk.ps1

# 4. Chạy trọn bộ Android trên một emulator thử nghiệm đang kết nối
# Script tự tạo SQL LocalDB riêng, nạp danh mục, mở API trên cổng 5118 rồi dọn dẹp.
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-emulator-isolated.ps1
```
File APK sau khi build hoàn tất nằm tại:
`frontend/app/build/outputs/apk/debug/app-debug.apk`

#### 4. Kiểm thử tích hợp trên emulator

**Mặc định không tạo tài khoản Firebase.** Chỉ thêm `-LiveFirebaseUi` khi được phép tạo **và xóa** tài khoản thử trong dự án `travelmate-5e48c`. Chuẩn bị đúng một emulator dùng riêng cho kiểm thử, cấu hình Firebase Android như trên và bật Email/Password. Không cần tài khoản có sẵn, quyền Admin, ADC hay tệp service account.

Từ `frontend/`, để trống cổng 5118 (không chạy API thủ công), rồi chạy:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-emulator-isolated.ps1 -LiveFirebaseUi
```

Script tạo LocalDB riêng, nạp danh mục, chạy API với DevAuth tắt và trỏ bản debug tới `http://10.0.2.2:5118`. Chỉ khi có cờ trên, script mới truyền `travelmateLiveSmoke=true` cho bộ kiểm thử. Trước khi đăng ký, bài test đối chiếu cả ID dự án của Firebase SDK lẫn dự án mà khóa API thực sự trỏ tới qua Identity Toolkit; nếu không xác nhận được, bài test dừng.

Một lượt chạy đủ hai bài tạo **ba tài khoản Email/Password** với địa chỉ và mật khẩu sinh mới: A và B cho luồng tạo/sửa/xóa chuyến đi và kiểm tra cô lập; PROFILE cho ảnh đại diện mặc định và khôi phục hồ sơ sau khi đăng nhập lại. Chuyến đi dùng điểm Biển Mỹ Khê từ danh mục đã nạp, không cần chuyến đi mẫu. Google Sign-In và chọn ảnh hệ thống không nằm trong hai bài này.

**Dọn dẹp:** sau mỗi bài, kể cả khi một bước UI thất bại, test chỉ thử tự xóa tài khoản đã gửi đăng ký trong chính bài đó. Mỗi lần xóa dùng một phiên SDK riêng: đăng nhập mới bằng mật khẩu của bài test, đối chiếu chính xác email và UID ghi nhận lúc đăng ký, rồi chờ Firebase xác nhận xóa. Thiếu UID hoặc sai danh tính thì không xóa; lỗi hoặc hết thời gian chờ khiến bài test thất bại. Script dọn LocalDB riêng, không dùng thao tác xóa Firebase để dọn SQL. Nếu tiến trình bị ngắt hoặc không xác nhận được kết quả, tài khoản có thể còn lại: báo cho người quản lý dự án đối chiếu lần chạy và UID trước khi xử lý; **không xóa hàng loạt theo tiền tố `tm.live.` hoặc chỉ dựa vào email**.

**Kiểm thử thêm lưu ảnh đại diện thật:** Chỉ bật `-LiveAvatar` khi được phép ghi và xóa ảnh thử trên Cloudinary `kcjavcwx`. Dùng `emulator-5554` dành riêng cho kiểm thử, không có sẵn app/dữ liệu TravelMate, và cấu hình Cloudinary ở backend như trên. `-LiveFirebaseUi` một mình không tải ảnh lên.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-emulator-isolated.ps1 -LiveFirebaseUi -LiveAvatar
```

Bài test dùng thêm một tài khoản Email/Password thử và trả một ảnh PNG tự tạo từ trình chọn ảnh mô phỏng, không đọc thư viện ảnh. Nút **Lưu**, upload Cloudinary, đọc hồ sơ từ API và hiển thị lại sau khi đăng nhập đều chạy thật. Script dùng thư mục `tm-avatar-<id-lần-chạy>` riêng, đối chiếu UID thử trước khi xóa đúng ảnh tải lên và kiểm tra Cloudinary không còn ảnh trong thư mục thử. Nếu cleanup không xác nhận được, chỉ đối soát thư mục của chính lần chạy; không xóa hàng loạt. Bài này không thay thế kiểm thử giao diện của trình chọn ảnh Android thật.

Nếu Firebase tạo được tài khoản nhưng API cục bộ không xác thực được token, hãy kiểm tra máy chạy API có truy cập được metadata tại `securetoken.google.com` và khóa ký công khai tại `www.googleapis.com` qua HTTPS hay không. Nếu đã xác nhận đường IPv6 tới Google bị lỗi nhưng IPv4 hoạt động, có thể đặt `DOTNET_SYSTEM_NET_DISABLEIPV6=1` riêng cho tiến trình API cục bộ khi chạy smoke test. Không tắt xác thực Firebase hoặc kiểm tra TLS để vượt qua bài kiểm thử.

Để chạy bộ unit/integration test backend và smoke test Auth/Trip/Profile API trên Windows từ thư mục gốc:

```powershell
dotnet test backend/TravelMate.sln
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-auth-trips.ps1
```
