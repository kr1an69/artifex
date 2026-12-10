# Artifex - Ứng dụng Bán Linh Kiện PC & Gaming Gear

Đồ án cuối kỳ môn Lập trình trên Thiết bị Di động - Khoa Công nghệ Thông tin, Trường Đại học Nông Lâm TP. Hồ Chí Minh.

- Giảng viên hướng dẫn: ThS. Võ Tấn Toàn

## Tổng quan

Artifex là ứng dụng thương mại điện tử Android Native chuyên bán linh kiện máy tính (PC) và thiết bị ngoại vi (Gaming gear), xây dựng theo mô hình Client-Server phân lớp:

- Android Client: Java 11 thuần, giao diện XML Material Components hỗ trợ chế độ Sáng/Tối (Light/Dark Mode), bộ font Be Vietnam Pro và Oxanium, lưu trữ giỏ hàng ngoại tuyến bằng Room Database (SQLite).
- Backend Web Services: Spring Boot 4.1.1 (Java 21), Spring Data JPA, kết nối cơ sở dữ liệu MySQL 8.0.
- Dịch vụ tích hợp: Firebase Authentication (Google Sign-In), TextBee SMS Gateway (OTP), Cloudinary (lưu trữ ảnh), OpenStreetMap osmdroid + CARTO Voyager (bản đồ showroom) và Google Gemini REST API (tư vấn cấu hình Build PC).

## Thành viên thực hiện

| STT | Họ và tên | MSSV | Phân hệ phụ trách |
| --- | --- | --- | --- |
| 1 | Trần Tuấn Anh (Nhóm trưởng) | 24130016 | Module 5 & 6: Bản đồ Showroom, Lịch sử đơn hàng, Trợ lý AI Build PC |
| 2 | Vũ Đăng Khoa | 24130151 | Module 1: Xác thực, Hồ sơ cá nhân & Sổ địa chỉ |
| 3 | Phan Thành Đạt | 24130048 | Module 2: Danh mục, Tìm kiếm & Lọc sản phẩm |
| 4 | Trần Văn Đức | 24130056 | Module 3: Chi tiết sản phẩm & Đánh giá (Rating/Reviews) |
| 5 | Trần Minh Hiếu | 24130092 | Module 4: Giỏ hàng Offline (Room DB) & Thanh toán đặt hàng |

## Tính năng chính

### 1. Xác thực, Hồ sơ cá nhân và Sổ địa chỉ
- Đăng ký và khôi phục mật khẩu bằng mã SMS OTP 6 chữ số (TextBee SMS Gateway, hiệu lực 3 phút, giới hạn 5 lần nhập sai, có cơ chế in log dự phòng ở môi trường local).
- Đăng nhập bằng Số điện thoại/Mật khẩu (băm một chiều BCrypt) hoặc Google Sign-In qua Jetpack Credential Manager và Firebase Authentication.
- Quản lý phiên bằng Stateless Token ký số HMAC-SHA256 (tự động gắn header `Authorization: Bearer <token>`, chống truy cập trái phép IDOR, thu hồi token khi đăng xuất hoặc đổi mật khẩu).
- Cập nhật thông tin cá nhân, chọn và nén ảnh đại diện (xử lý EXIF) tải lên Cloudinary.
- Quản lý sổ địa chỉ giao hàng đồng bộ giữa MySQL và thiết bị.

### 2. Danh mục, Tìm kiếm và Lọc sản phẩm
- Hiển thị danh mục linh kiện theo hàng ngang và danh sách sản phẩm dạng lưới 2 cột.
- Tìm kiếm theo từ khóa có cơ chế debounce.
- Lọc đa tiêu chí (danh mục, khoảng giá, tình trạng tồn kho, sản phẩm giảm giá) và sắp xếp linh hoạt bằng Spring Data JPA Specification và Pageable.
- Phân trang tự động khi cuộn (infinite scroll), tải và lưu đệm ảnh qua Glide.

### 3. Chi tiết linh kiện và Đánh giá người dùng
- Hiển thị thông số kỹ thuật, giá bán, tồn kho và bộ chọn số lượng để thêm vào giỏ hàng hoặc mua ngay.
- Thống kê điểm đánh giá trung bình, biểu đồ phân bố 1-5 sao, lọc nhận xét theo mức sao hoặc có ảnh.
- Gửi đánh giá mới kèm ảnh thực tế tải lên Cloudinary.

### 4. Giỏ hàng ngoại tuyến và Thanh toán
- Lưu trữ giỏ hàng cục bộ trên thiết bị bằng Room Database (SQLite), hoạt động ngay cả khi không có kết nối mạng và giữ dữ liệu sau khi đóng ứng dụng.
- Xử lý đọc/ghi Room bất đồng bộ bằng `ExecutorService` và `Handler(Looper.getMainLooper())`, cập nhật danh sách tối ưu bằng `DiffUtil`.
- Đặt hàng (Checkout) đồng bộ lên MySQL trong giao dịch nguyên tử (`@Transactional`), tự động tính tổng tiền phía máy chủ và trừ tồn kho.

### 5. Bản đồ Showroom đa luồng và Lịch sử đơn hàng
- Hiển thị bản đồ OpenStreetMap (`osmdroid` kết hợp nguồn tile CARTO Voyager, tự động dự phòng sang MAPNIK nếu không cấu hình key) và cắm marker các chi nhánh showroom Artifex.
- Hỗ trợ phóng to bản đồ toàn màn hình, gọi hotline trực tiếp và mở chỉ đường.
- Định vị GPS (`FusedLocationProviderClient`), tính khoảng cách và sắp xếp chi nhánh gần nhất trên luồng nền bằng `ExecutorService` kết hợp `Handler(Looper.getMainLooper())`.
- Xem, lọc lịch sử đơn hàng theo trạng thái và hủy đơn hàng ở trạng thái `PENDING` kèm hoàn trả tồn kho tự động trong giao dịch `@Transactional`.

### 6. Trợ lý ảo Google Gemini AI tư vấn Build PC
- Tư vấn cấu hình Build PC theo ngân sách, nhu cầu sử dụng (Gaming, Đồ họa/Render, Văn phòng/Lập trình) và ghi chú riêng.
- Kiến trúc Backend Proxy sử dụng `java.net.http.HttpClient` (JDK 21) kết hợp dữ liệu tồn kho thực tế từ MySQL (RAG đơn giản), bảo vệ API Key ở máy chủ và đối chiếu `productId` thật để chống bịa dữ liệu.
- Cơ chế dự phòng hai tầng (fallback model và bộ gợi ý nội bộ theo socket phần cứng) khi mất mạng hoặc hết hạn mức API.
- Thêm toàn bộ cấu hình được đề xuất vào giỏ hàng Room DB bằng đa luồng chỉ với một thao tác.

## Công nghệ sử dụng

| Nhóm thành phần | Công nghệ / Thư viện | Phiên bản |
| --- | --- | --- |
| Android Client | Java Native (minSdk 24, compileSdk/targetSdk 37) | Java 11 |
| Giao diện (UI) | XML Material Components, SwipeRefreshLayout | Material / AndroidX |
| Kết nối mạng | Retrofit 2, Gson, OkHttp Logging Interceptor | 2.11.0 / 4.12.0 |
| Lưu trữ cục bộ | Room Database (SQLite) | 2.6.1 |
| Tải và cache ảnh | Glide | 4.16.0 |
| Backend Web Services | Spring Boot, Spring Data JPA, Validation, Lombok | 4.1.1 (Java 21) |
| Cơ sở dữ liệu | MySQL | 8.0 |
| Xác thực và Bảo mật | Firebase Auth, Credential Manager, Firebase Admin, BCrypt, TextBee SMS | BOM 33.5.1 / 1.3.0 / Admin 9.11.0 |
| Lưu trữ ảnh đám mây | Cloudinary Java SDK | 1.38.0 |
| Bản đồ và Định vị | osmdroid (CARTO Voyager), Play Services Location | 6.1.18 / 21.3.0 |
| Trí tuệ nhân tạo | Google Gemini REST API (`java.net.http.HttpClient`) | JDK 21 |
| Kiểm thử | JUnit 5, Mockito, Spring Boot Test, Postman | Spring Boot Test |

## Cấu trúc thư mục

```text
artifex/
├── android/                          # Ứng dụng Android Native (Java 11, Gradle Kotlin DSL)
│   └── app/src/main/java/com/artifex/app/
│       ├── MainActivity.java
│       ├── api/                      # ApiService, RetrofitClient (auto host fallback + Bearer token)
│       ├── data/
│       │   ├── local/                # Room Database: AppDatabase, CartDao, CartItem, CartRepository
│       │   └── model/                # DTO đánh giá sản phẩm
│       └── ui/
│           ├── ai/                   # AiAdvisorBottomSheet, AiProductAdapter
│           ├── auth/                 # AuthFragment, FirebaseAuthHelper, CloudinaryHelper, SharedPrefManager
│           ├── cart/                 # CartFragment, CartAdapter, CheckoutBottomSheet
│           ├── catalog/              # CatalogFragment, CategoryAdapter, ProductAdapter
│           ├── detail/               # DetailFragment, ReviewAdapter
│           └── store/                # StoreFragment, StoreAdapter, OrderHistoryFragment/Activity
├── backend/                          # Máy chủ Spring Boot 4.1.1 (Java 21, Maven)
│   └── src/
│       ├── main/java/com/artifex/backend/
│       │   ├── config/               # CloudinaryConfig, CorsConfig
│       │   ├── controller/           # 10 REST Controllers
│       │   ├── dto/                  # Request / Response DTOs
│       │   ├── entity/               # 8 JPA Entities
│       │   ├── repository/           # 8 Spring Data JPA Repositories
│       │   └── service/              # AiConsultService, CloudinaryService, FirebaseLoginService, TokenService...
│       └── test/java/com/artifex/backend/
│                                     # Unit Tests cho Controller và Service
├── database/
│   └── seed_data.sql                 # Script khởi tạo schema và dữ liệu mẫu MySQL
└── run_backend.bat                   # Script Windows thiết lập adb reverse và khởi chạy Backend
```

### Cơ sở dữ liệu

- MySQL (`artifex_db`): gồm 8 bảng nghiệp vụ: `users`, `user_addresses`, `categories`, `products`, `reviews`, `stores`, `orders`, `order_details`.
- Room SQLite trên thiết bị (`artifex_local.db`): gồm bảng `cart_items` phục vụ giỏ hàng offline.

## Danh sách nhóm REST API chính

| Nhóm chức năng | Endpoint tiêu biểu | Phương thức |
| --- | --- | --- |
| Kiểm tra hệ thống | `/api/health` | GET |
| Xác thực và OTP | `/api/auth/register/send-otp`, `/api/auth/register`, `/api/auth/login`, `/api/auth/firebase`, `/api/auth/logout`, `/api/auth/forgot-password/*` | POST |
| Người dùng và Sổ địa chỉ | `/api/users/{id}`, `/api/users/{id}/password`, `/api/users/{id}/avatar/upload`, `/api/users/{id}/addresses`, `/api/users/{id}/addresses/{addressId}` | GET, POST, PUT, DELETE |
| Danh mục và Sản phẩm | `/api/categories`, `/api/products`, `/api/products/{id}`, `/api/products/{id}/image` | GET, POST |
| Đánh giá sản phẩm | `/api/reviews/product/{productId}`, `/api/reviews/product/{productId}/summary`, `/api/reviews`, `/api/reviews/upload-image` | GET, POST |
| Đặt hàng | `/api/orders`, `/api/orders/{id}` | POST, GET |
| Showroom và Lịch sử đơn | `/api/stores`, `/api/orders/user/{userId}`, `/api/orders/{orderId}/cancel` | GET, PUT |
| Trợ lý AI Build PC | `/api/ai/status`, `/api/ai/consult` | GET, POST |

## Hướng dẫn cài đặt và chạy dự án

### Yêu cầu môi trường

- JDK 21 (cho Backend Spring Boot)
- MySQL 8.0 (chạy trên cổng mặc định `3306`)
- Android Studio (hỗ trợ Android SDK API 24 trở lên và Gradle)
- Thiết bị Android thật (cắm cáp USB bật USB Debugging) hoặc Android Emulator

### Bước 1: Khởi tạo cơ sở dữ liệu MySQL

1. Đảm bảo dịch vụ MySQL đang chạy tại `localhost:3306`.
2. Import file `database/seed_data.sql` vào MySQL để tạo database `artifex_db` cùng dữ liệu mẫu (người dùng, danh mục, linh kiện PC, showroom):

```bash
mysql -u root -p < database/seed_data.sql
```

### Bước 2: Cấu hình biến môi trường và khóa dịch vụ

#### Phía Backend
Tạo file `.env` tại thư mục gốc `artifex/` (hoặc `artifex/backend/.env`):

```properties
SPRING_DATASOURCE_USERNAME=root
SPRING_DATASOURCE_PASSWORD=your_mysql_password
ARTIFEX_JWT_SECRET=your_hmac_sha256_secret_key

# Tuy chon: TextBee SMS OTP (neu bo trong, ma OTP se in ra console khi ARTIFEX_OTP_LOG_ENABLED=true)
TEXTBEE_DEVICE_ID=
TEXTBEE_API_KEY=
ARTIFEX_OTP_LOG_ENABLED=true

# Tuy chon: Cloudinary upload anh
CLOUDINARY_CLOUD_NAME=
CLOUDINARY_API_KEY=
CLOUDINARY_API_SECRET=

# Tuy chon: Firebase Admin xac thuc Google Sign-In
FIREBASE_PROJECT_ID=

# Tuy chon: Google Gemini AI Advisor (neu bo trong, he thong dung bo goi y du phong noi bo)
GEMINI_API_KEY=
GEMINI_MODEL=gemini-3.5-flash-lite
GEMINI_FALLBACK_MODELS=gemini-2.5-flash,gemini-2.0-flash
```

Nếu sử dụng tính năng đăng nhập Google qua Firebase, đặt file service account `firebase-adminsdk.json` vào `backend/src/main/resources/`.

#### Phía Android
- Nếu sử dụng đăng nhập Google, đặt file `google-services.json` vào `android/app/` (nếu không có, ứng dụng vẫn build được nhưng không dùng được Google Sign-In).
- Nếu sử dụng nguồn tile bản đồ CARTO Voyager có API key, thêm vào `android/local.properties` (nếu bỏ trống, ứng dụng tự động dùng MAPNIK):

```properties
CARTO_API_KEY=your_carto_api_key
```

### Bước 3: Chạy Backend Spring Boot

Trên Windows, có thể chạy trực tiếp script tại thư mục gốc (tự động thiết lập `adb reverse tcp:8080 tcp:8080` và chạy Spring Boot):

```bat
run_backend.bat
```

Hoặc chạy thủ công bằng Maven Wrapper trong thư mục `backend/`:

```bash
cd backend
./mvnw spring-boot:run
```

Backend mặc định lắng nghe tại `http://localhost:8080` (kiểm tra nhanh tại `GET /api/health`).

### Bước 4: Chạy ứng dụng Android

1. Mở thư mục `android/` trong Android Studio và chờ Gradle Sync hoàn tất.
2. Nếu chạy trên máy thật qua cáp USB, đảm bảo đã chạy lệnh chuyển tiếp cổng:

```bash
adb reverse tcp:8080 tcp:8080
```

3. Nhấn Run để cài đặt và chạy ứng dụng. `RetrofitClient` tự động thử lần lượt các địa chỉ `127.0.0.1`, `10.0.2.2` (Android Emulator), `10.0.3.2` (Genymotion) và `localhost` trên cổng `8080`.

### Bước 5: Chạy Unit Tests (Backend)

```bash
cd backend
./mvnw test
```

## Giới hạn hiện tại

- Luồng thanh toán hiện dừng ở mức ghi nhận đơn hàng theo hình thức thanh toán khi nhận hàng (COD), chưa tích hợp cổng thanh toán trực tuyến thực tế (VNPay, MoMo, ZaloPay).
- Chưa có trang quản trị (Admin Dashboard) riêng biệt; thao tác quản trị thực hiện qua REST API (Postman) hoặc trực tiếp trên cơ sở dữ liệu.
- Ngoại trừ giỏ hàng cục bộ (Room Database) và danh sách showroom dự phòng, các chức năng còn lại yêu cầu kết nối mạng tới máy chủ Backend cục bộ và Internet.
