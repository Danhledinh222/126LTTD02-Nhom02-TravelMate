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
   - Đăng ký, đăng nhập, quên mật khẩu, trải nghiệm khách (Guest mode) và tài khoản demo.
2. **Trang chủ (`ui/home`):**
   - Lời chào cá nhân hóa, thanh tìm kiếm nhanh điểm đến.
   - Thẻ dự báo thời tiết nhanh, danh sách điểm đến nổi bật và hành trình đang lên kế hoạch.
3. **Khám phá Điểm đến (`ui/explore`):**
   - Bộ sưu tập trải nghiệm theo mùa, danh mục du lịch (Biển, Thiên nhiên, Ẩm thực, Văn hóa,...).
   - Tìm kiếm thông minh hỗ trợ tiếng Việt có dấu, không dấu và tìm kiếm theo từ khóa rút gọn.
4. **Chi tiết Điểm đến & Đánh giá (`ui/destination-review`):**
   - Thư viện hình ảnh sắc nét, thông số chi phí, thời gian tham quan lý tưởng.
   - Đánh giá sao, nhận xét của du khách kèm bộ lọc nhận xét theo số sao.
5. **Bản đồ Du lịch Tương tác (`ui/map`):**
   - Tích hợp Google Maps SDK hiển thị tọa độ các điểm đến với marker tùy chỉnh theo danh mục.
   - Thẻ xem nhanh thông tin khi chạm marker và dẫn hướng chi tiết.
6. **Lập Kế hoạch Du lịch Thông minh (`ui/trip-planner`):**
   - **Lập lịch trình AI:** Đề xuất tự động theo số ngày, đối tượng đi cùng, ngân sách dự kiến và sở thích.
   - **Tạo lịch trình thủ công:** Chọn ngày trực quan với lưới lịch 7 cột tự co giãn, tìm kiếm và chọn điểm dừng với thẻ ảnh lớn (176dp) hiện đại, tự động phân bổ đều vào các ngày.
7. **Chi tiết Chuyến đi & Quản lý Chi phí (`ui/trip-planner`):**
   - Xem lịch trình chi tiết theo từng ngày, đánh dấu trạng thái "Đã ghé thăm" thời gian thực.
   - Quản lý chi tiêu thực tế, theo dõi ngân sách còn lại/vượt định mức kèm tỷ lệ trực quan.
8. **Nhật ký Hành trình (`ui/journal`):**
   - Ghi lại cảm xúc, câu chuyện từng ngày chuyến đi, đính kèm ảnh kỷ niệm và quản lý danh sách nhật ký cá nhân.
9. **Dự báo Thời tiết Trực tuyến (`ui/weather`):**
   - Tích hợp OpenWeatherMap API cập nhật nhiệt độ, tình trạng thời tiết hiện tại và dự báo theo ngày cho từng điểm đến.
   - Cơ chế bộ nhớ đệm (Cache) thông minh giúp xem lại thông tin ngay cả khi mất mạng.
10. **Hồ sơ Cá nhân & Bộ sưu tập (`ui/profile`):**
    - Quản lý thông tin cá nhân, avatar, danh sách địa điểm yêu thích và thống kê chuyến đi đã hoàn thành.
11. **Cổng Quản trị Viên (`ui/admin`):**
    - Mục **Quản trị TravelMate** chỉ xuất hiện trong tab **Cá nhân** khi tài khoản Firebase có vai trò `admin` do backend trả về. Tài khoản thường, Demo và Khách không thấy mục này và không thể mở trực tiếp các màn hình quản trị.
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
  - **Local (Android):** Room (`TravelMateDatabase` phân tách theo phạm vi UID Firebase / `demo` / `guest`) và bộ nhớ đệm/tài nguyên cục bộ.
  - **Backend & Database:** ASP.NET Core 10 Web API tổ chức theo lớp (`Controllers`, `Services`, `Data`, `Entities`, `DTOs`, `Middleware`, `Validation`, `Helpers`), Entity Framework Core 10, SQL Server LocalDB (`TravelMateDb`).
- **Xác thực, Hồ sơ & Lưu trữ ảnh:**
  - Firebase Authentication (Email/Password & Google Sign-In qua Credential Manager), xác thực JWT Bearer bằng khóa công khai Google JWKS cho project `travelmate-5e48c`.
  - Đồng bộ hồ sơ người dùng (`POST /api/auth/login`, `GET /api/auth/me`, `PUT /api/auth/me`): giữ nguyên tên, nơi sinh sống và ảnh đại diện đã lưu khi đăng nhập lại; không tự dùng ảnh hồ sơ Google làm avatar mặc định (hiển thị `ic_default_avatar` khi người dùng chưa chọn ảnh). Khi chỉ sửa tên/nơi sinh sống trên Android, ứng dụng không gửi lại `avatarUrl` từ cache.
  - Cloudinary (`POST /api/media/images`, `DELETE /api/media/images`) lưu tệp ảnh thực tế; SQL Server chỉ lưu URL HTTPS (`Users.AvatarUrl`, `Trips.CoverImageUrl`, `TripStops.ImageUrl`). Khi thay/xóa ảnh đại diện hoặc cập nhật/xóa chuyến đi, backend tự kiểm tra tham chiếu trên toàn bộ bảng và dọn best-effort các ảnh Cloudinary thuộc quyền sở hữu người dùng không còn được sử dụng (`DELETE /api/media/images` trả `409 Conflict` nếu ảnh vẫn đang được tham chiếu).
- **Dịch vụ mạng & API bên thứ ba:**
  - Google Play Services Maps (`com.google.android.gms:play-services-maps:19.0.0`)
  - OpenWeatherMap Current & Forecast 2.5 REST API qua kết nối an toàn.
- **Testing Frameworks:**
  - JUnit 4, AndroidX Test Core & Ext JUnit, Espresso Core, Room Testing.

---

## 📂 Cấu Trúc Monorepo

- `frontend/` — Ứng dụng Android (Kotlin + Room + ViewBinding + Firebase Auth)
- `backend/` — ASP.NET Core 10 Web API + EF Core 10 + SQL Server LocalDB + Swagger + Cloudinary

---

## 💻 Hướng Dẫn Cài Đặt & Chạy Ứng Dụng

### Phần 1: Backend API (`backend/`)

#### 1. Yêu cầu môi trường
- **.NET SDK:** .NET 10.0+
- **Database:** SQL Server LocalDB (`(localdb)\MSSQLLocalDB`)

#### 2. Cấu hình cục bộ (không commit bí mật)
- Mặc định `backend/src/TravelMate.Api/appsettings.json` kết nối LocalDB `TravelMateDb` và xác thực Firebase ID token cho `Firebase:ProjectId = "travelmate-5e48c"`.
- Để dùng tính năng tải/xóa ảnh thật qua Cloudinary, cấu hình qua **User Secrets** hoặc biến môi trường (không đưa `ApiSecret` vào Git):
```powershell
dotnet user-secrets set "Cloudinary:CloudName" "<your-cloud-name>" --project backend/src/TravelMate.Api
dotnet user-secrets set "Cloudinary:ApiKey" "<your-api-key>" --project backend/src/TravelMate.Api
dotnet user-secrets set "Cloudinary:ApiSecret" "<your-api-secret>" --project backend/src/TravelMate.Api
```
Các lệnh trên chạy từ thư mục gốc. Có thể dùng `Cloudinary__CloudName`, `Cloudinary__ApiKey` và `Cloudinary__ApiSecret` thay cho User Secrets. Backend không cần Firebase Admin SDK key.

#### 3. Khởi tạo Database & Chạy API với Swagger
```powershell
cd backend

# Khôi phục dotnet-ef và áp dụng migration lên LocalDB
dotnet tool restore
dotnet tool run dotnet-ef database update --project src/TravelMate.Api

# Chạy API ở môi trường Development (HTTP: http://localhost:5118, HTTPS: https://localhost:7257)
dotnet run --project src/TravelMate.Api --launch-profile https
```
- Mở **Swagger UI** tại: `http://localhost:5118/swagger/index.html` (hoặc `https://localhost:7257/swagger/index.html`).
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
OPEN_WEATHER_API_KEY=YOUR_OPENWEATHER_API_KEY_HERE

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

# 3. Kiểm tra Lint
.\gradlew.bat lintDebug

# 4. Chạy các Instrumented UI Tests trên máy ảo/thiết bị đang kết nối
.\gradlew.bat connectedDebugAndroidTest
```
File APK sau khi build hoàn tất nằm tại:
`frontend/app/build/outputs/apk/debug/app-debug.apk`

#### 4. Kiểm thử tích hợp trên emulator

Các bài kiểm thử thông thường không tạo tài khoản Firebase. Để kiểm tra thêm luồng Email/Password, tạo/sửa/xóa chuyến đi qua API, cô lập giữa hai tài khoản, ảnh đại diện mặc định trên ba màn hình và khôi phục hồ sơ sau khi đăng nhập lại, hãy cấu hình Firebase, chạy API Development ở `http://localhost:5118` với DevAuth tắt, rồi chạy từ `frontend/`:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.travelmateLiveSmoke=true"
```

Chỉ bật cờ này với dự án Firebase dùng cho kiểm thử: bài test tạo hai tài khoản `tm.live.*@example.com`. Bài test xóa chuyến đi qua UI; các tài khoản test vẫn tồn tại trong Firebase và LocalDB. Google Sign-In và chọn ảnh hệ thống cần thử riêng trên emulator.

Để chạy bộ unit/integration test backend và smoke test Auth/Trip/Profile API trên Windows từ thư mục gốc:

```powershell
dotnet test backend/TravelMate.sln
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-auth-trips.ps1
```
