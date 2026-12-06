package com.artifex.backend.controller;

import com.artifex.backend.dto.AuthDTO.*;
import com.artifex.backend.entity.User;
import com.artifex.backend.repository.UserRepository;
import com.artifex.backend.service.PasswordUtils;
import com.artifex.backend.service.PhoneUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class AuthController {

    private final UserRepository userRepository;
    private final com.artifex.backend.service.FirebaseLoginService firebaseLoginService;
    private final com.artifex.backend.service.TokenService tokenService;

    @Value("${sms.textbee.device-id:}")
    private String textBeeDeviceId;

    @Value("${sms.textbee.api-key:}")
    private String textBeeApiKey;

    @Value("${artifex.otp.log-enabled:true}")
    private boolean otpLogEnabled = true;

    // Lưu mã OTP tạm thời trong bộ nhớ với thời hạn 3 phút (180.000 ms), giới hạn tối đa 5 lần nhập sai
    private static final long OTP_EXPIRATION_MS = 180 * 1000L;
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final String GMAIL_REGEX = "^[a-zA-Z0-9._%+-]+@gmail\\.com$";
    private static final int MAX_FULL_NAME_LENGTH = 100;
    private static final int MAX_EMAIL_LENGTH = 100;
    private static final int MAX_ADDRESS_LENGTH = 255;
    private final Map<String, OtpRecord> otpStorage = new ConcurrentHashMap<>();

    private static class OtpRecord {
        final String otpCode;
        final long expiresAt;
        int failedAttempts;
        boolean verified;
        long verifiedUntil;

        OtpRecord(String otpCode, long expiresAt) {
            this.otpCode = otpCode;
            this.expiresAt = expiresAt;
            this.failedAttempts = 0;
            this.verified = false;
            this.verifiedUntil = 0L;
        }
    }

    private record ResetOtpValidation(
            User user,
            String storageKey,
            OtpRecord record,
            ResponseEntity<Map<String, Object>> errorResponse
    ) {}

    /**
     * Bước 1 Đăng ký: Kiểm tra Số điện thoại, gửi mã xác thực SMS OTP thật.
     */
    @PostMapping("/register/send-otp")
    public ResponseEntity<Map<String, Object>> sendRegisterOtp(@RequestBody RegisterOtpRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();

        String phone = request.getPhone() != null ? request.getPhone().trim() : "";

        if (phone.isEmpty()) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập Số điện thoại!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String domesticPhone = PhoneUtils.toDomesticVietnamPhone(phone);
        if (!PhoneUtils.isPhoneNumber(phone)) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập đúng Số điện thoại di động (10 chữ số) để nhận mã OTP!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String email = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
        if (!email.isEmpty()) {
            if (email.length() > MAX_EMAIL_LENGTH) {
                response.put("status", "ERROR");
                response.put("message", "Email không được vượt quá " + MAX_EMAIL_LENGTH + " ký tự!");
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
            if (!email.matches(GMAIL_REGEX)) {
                response.put("status", "ERROR");
                response.put("message", "Email phải có định dạng @gmail.com hợp lệ (ví dụ: ten@gmail.com)!");
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
            if (userRepository.existsByEmail(email)) {
                response.put("status", "ERROR");
                response.put("message", "Email này đã được sử dụng cho một tài khoản khác!");
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        }

        if (findUserByNormalizedPhone(phone).isPresent()) {
            response.put("status", "ERROR");
            response.put("message", "Số điện thoại này đã được đăng ký cho tài khoản khác!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        purgeExpiredOtps();
        String storageKey = "reg:" + domesticPhone;
        OtpRecord existingRecord = otpStorage.get(storageKey);
        if (existingRecord != null && System.currentTimeMillis() < existingRecord.expiresAt) {
            long remainingSeconds = Math.max(1, (existingRecord.expiresAt - System.currentTimeMillis()) / 1000L);
            response.put("status", "ERROR");
            response.put("message", "Mã OTP đã được gửi. Vui lòng đợi " + remainingSeconds + " giây trước khi yêu cầu lại!");
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(response);
        }

        // Sinh mã OTP 6 chữ số ngẫu nhiên
        String otpCode = String.format("%06d", ThreadLocalRandom.current().nextInt(100000, 1000000));
        otpStorage.put(storageKey, new OtpRecord(otpCode, System.currentTimeMillis() + OTP_EXPIRATION_MS));

        // Gửi tin nhắn SMS thật qua gateway TextBee
        String smsMessage = "[ARTIFEX PC] Ma xac thuc OTP tao tai khoan Artifex cua ban la: " + otpCode + " (Hieu luc 3 phut). Tuyet doi khong chia se ma nay!";
        boolean gatewaySent = sendRealSmsViaGateway(domesticPhone, otpCode, smsMessage);

        String masked = maskContactInfo(domesticPhone);
        logOtpDispatch("DANG KY TAI KHOAN MOI", masked, otpCode, gatewaySent);

        if (!gatewaySent) {
            otpStorage.remove(storageKey);
            response.put("status", "ERROR");
            response.put("gatewaySent", false);
            response.put("message", "Không thể gửi tin nhắn SMS OTP lúc này. Vui lòng kiểm tra cấu hình hoặc kết nối SMS Gateway và thử lại!");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response);
        }

        response.put("status", "SUCCESS");
        response.put("gatewaySent", true);
        response.put("message", "Đã gửi mã xác thực OTP tới số " + masked + ". Mã có hiệu lực trong 3 phút.");
        return ResponseEntity.ok(response);
    }

    /**
     * Bước 2 Đăng ký: Xác thực mã OTP và hoàn tất lưu tài khoản mới vào cơ sở dữ liệu.
     */
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody RegisterRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();

        String fullName = request.getFullName() != null ? request.getFullName().trim() : "";
        String phone = request.getPhone() != null ? request.getPhone().trim() : "";
        String password = request.getPassword() != null ? request.getPassword() : "";
        String otpInput = request.getOtp() != null ? request.getOtp().trim() : "";
        String email = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
        String address = request.getAddress() != null ? request.getAddress().trim() : null;

        if (fullName.isEmpty() || phone.isEmpty() || password.isEmpty()) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập đầy đủ thông tin bắt buộc!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        if (fullName.length() > MAX_FULL_NAME_LENGTH) {
            response.put("status", "ERROR");
            response.put("message", "Họ và tên không được vượt quá " + MAX_FULL_NAME_LENGTH + " ký tự!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        if (address != null && address.length() > MAX_ADDRESS_LENGTH) {
            response.put("status", "ERROR");
            response.put("message", "Địa chỉ không được vượt quá " + MAX_ADDRESS_LENGTH + " ký tự!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String passwordError = PasswordUtils.validateRawPassword(password);
        if (passwordError != null) {
            response.put("status", "ERROR");
            response.put("message", passwordError);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String domesticPhone = PhoneUtils.toDomesticVietnamPhone(phone);
        if (!PhoneUtils.isPhoneNumber(phone) || findUserByNormalizedPhone(phone).isPresent()) {
            response.put("status", "ERROR");
            response.put("message", "Số điện thoại không hợp lệ hoặc đã được đăng ký!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        // Kiểm tra và bắt buộc Email phải có định dạng @gmail.com hợp lệ
        if (email.isEmpty()) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập địa chỉ Email (@gmail.com)!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }
        if (email.length() > MAX_EMAIL_LENGTH) {
            response.put("status", "ERROR");
            response.put("message", "Email không được vượt quá " + MAX_EMAIL_LENGTH + " ký tự!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }
        if (!email.matches(GMAIL_REGEX)) {
            response.put("status", "ERROR");
            response.put("message", "Email phải có định dạng @gmail.com hợp lệ (ví dụ: ten@gmail.com)!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }
        if (userRepository.existsByEmail(email)) {
            response.put("status", "ERROR");
            response.put("message", "Email này đã được sử dụng cho một tài khoản khác!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String storageKey = "reg:" + domesticPhone;
        ResponseEntity<Map<String, Object>> otpError = verifyAndConsumeRegisterOtp(storageKey, otpInput);
        if (otpError != null) {
            return otpError;
        }

        User newUser = User.builder()
                .username("phone_" + java.util.UUID.randomUUID())
                .email(email)
                .password(PasswordUtils.hash(password))
                .fullName(fullName)
                .phone(domesticPhone)
                .address(address != null && !address.isEmpty() ? address : null)
                .avatarUrl("https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?auto=format&fit=crop&w=300&q=80")
                .role("USER")
                .build();

        User savedUser;
        try {
            savedUser = userRepository.save(newUser);
        } catch (DataIntegrityViolationException e) {
            response.put("status", "ERROR");
            response.put("message", "Số điện thoại hoặc Email này đã được sử dụng cho một tài khoản khác!");
            return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
        }

        User effectiveUser = savedUser != null ? savedUser : newUser;
        Long targetId = effectiveUser.getId() != null ? effectiveUser.getId() : newUser.getId();
        String role = effectiveUser.getRole() != null ? effectiveUser.getRole() : newUser.getRole();
        String token = tokenService.generateToken(targetId, role);

        response.put("status", "SUCCESS");
        response.put("message", "Đăng ký tài khoản thành công!");
        response.put("token", token);
        response.put("user", effectiveUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();

        if (request.getPhone() == null || request.getPassword() == null) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập đầy đủ thông tin đăng nhập!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String input = request.getPhone().trim();
        Optional<User> userOpt = PhoneUtils.isPhoneNumber(input)
                ? findUserByNormalizedPhone(input) : Optional.empty();

        if (userOpt.isEmpty() || !PasswordUtils.matches(request.getPassword(), userOpt.get().getPassword())) {
            response.put("status", "ERROR");
            response.put("message", "Số điện thoại hoặc mật khẩu không chính xác!");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }

        User user = userOpt.get();
        // Tự động nâng cấp mật khẩu plaintext mẫu (ví dụ từ seed_data.sql) lên BCrypt khi đăng nhập thành công
        if (!PasswordUtils.isBcryptHash(user.getPassword())) {
            user.setPassword(PasswordUtils.hash(request.getPassword()));
            User saved = userRepository.save(user);
            if (saved != null) {
                user = saved;
            }
        }

        String token = tokenService.generateToken(user.getId(), user.getRole());

        response.put("status", "SUCCESS");
        response.put("message", "Đăng nhập thành công!");
        response.put("token", token);
        response.put("user", user);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/firebase")
    public ResponseEntity<Map<String, Object>> firebaseLogin(@RequestBody FirebaseLoginRequest request) {
        try {
            return ResponseEntity.ok(firebaseLoginService.login(request.getIdToken()));
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Map.of(
                    "status", "ERROR", "message", e.getReason() != null ? e.getReason() : "Xác thực thất bại!"));
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "status", "ERROR", "message", "Tài khoản vừa thay đổi. Vui lòng đăng nhập lại."));
        }
    }

    // ==================== QUÊN MẬT KHẨU TÀI KHOẢN THƯỜNG (GỬI SMS OTP THẬT TỚI SỐ ĐIỆN THOẠI) ====================

    /**
     * Bước 1: Xác minh Số điện thoại đã đăng ký và gửi tin nhắn SMS OTP 6 chữ số.
     */
    @PostMapping("/forgot-password/send-otp")
    public ResponseEntity<Map<String, Object>> requestForgotPasswordOtp(@RequestBody ForgotPasswordOtpRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();

        String contactInput = request.getPhone() != null ? request.getPhone().trim() : "";
        if (!PhoneUtils.isPhoneNumber(contactInput)) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập số điện thoại hợp lệ!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }
        Optional<User> userOpt = findUserByNormalizedPhone(contactInput);
        if (userOpt.isEmpty()) {
            response.put("status", "ERROR");
            response.put("message", "Không tìm thấy tài khoản với số điện thoại này!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }
        if (PasswordUtils.isFirebaseOnlyAccount(userOpt.get().getPassword())) {
            response.put("status", "ERROR");
            response.put("message", "Tài khoản này đăng nhập bằng Google nên không thể đổi mật khẩu tại đây. Vui lòng tự đổi mật khẩu trên tài khoản Google bên ngoài!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }
        User user = userOpt.get();

        purgeExpiredOtps();
        String resetKey = "reset:" + PhoneUtils.normalizeVietnamPhone(user.getPhone());
        OtpRecord existingRecord = otpStorage.get(resetKey);
        if (existingRecord != null && System.currentTimeMillis() < existingRecord.expiresAt) {
            long remainingSeconds = Math.max(1, (existingRecord.expiresAt - System.currentTimeMillis()) / 1000L);
            response.put("status", "ERROR");
            response.put("message", "Mã OTP đã được gửi. Vui lòng đợi " + remainingSeconds + " giây trước khi yêu cầu lại!");
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(response);
        }

        String otpCode = String.format("%06d", ThreadLocalRandom.current().nextInt(100000, 1000000));
        otpStorage.put(resetKey, new OtpRecord(otpCode, System.currentTimeMillis() + OTP_EXPIRATION_MS));

        String targetPhone = PhoneUtils.toDomesticVietnamPhone(user.getPhone());
        boolean gatewaySent = false;
        if (!targetPhone.isEmpty()) {
            gatewaySent = sendRealSmsViaGateway(targetPhone, otpCode);
        }

        String maskedContact = maskContactInfo(!targetPhone.isEmpty() ? targetPhone : contactInput);
        logOtpDispatch("KHOI PHUC MAT KHAU", maskedContact, otpCode, gatewaySent);

        if (!gatewaySent) {
            otpStorage.remove(resetKey);
            response.put("status", "ERROR");
            response.put("gatewaySent", false);
            response.put("message", "Không thể gửi tin nhắn SMS OTP lúc này. Vui lòng kiểm tra cấu hình hoặc kết nối SMS Gateway và thử lại!");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response);
        }

        response.put("status", "SUCCESS");
        response.put("message", "Đã gửi mã OTP (6 chữ số) tới " + maskedContact + ". Mã có hiệu lực trong 3 phút.");
        response.put("phone", targetPhone);
        response.put("maskedContact", maskedContact);
        response.put("targetPhone", targetPhone);
        response.put("gatewaySent", true);
        return ResponseEntity.ok(response);
    }

    /**
     * Bước 2: Xác thực mã OTP 6 chữ số trước khi chuyển sang bước đặt mật khẩu mới.
     */
    @PostMapping("/forgot-password/verify-otp")
    public ResponseEntity<Map<String, Object>> verifyForgotPasswordOtp(@RequestBody ForgotPasswordVerifyOtpRequest request) {
        String phoneInput = request.getPhone() != null ? request.getPhone().trim() : "";
        String otpInput = request.getOtp() != null ? request.getOtp().trim() : "";

        ResetOtpValidation validation = validateResetOtp(phoneInput, otpInput, false);
        if (validation.errorResponse() != null) {
            return validation.errorResponse();
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "SUCCESS");
        response.put("message", "Xác thực mã OTP thành công! Vui lòng đặt mật khẩu mới.");
        return ResponseEntity.ok(response);
    }

    /**
     * Bước 3: Kiểm tra mã OTP 6 chữ số, cập nhật mật khẩu mới và trả về thông tin User để đăng nhập ngay.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> resetPasswordWithOtp(@RequestBody ForgotPasswordRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();

        String phoneInput = request.getPhone() != null ? request.getPhone().trim() : "";
        String otpInput = request.getOtp() != null ? request.getOtp().trim() : "";
        String newPassword = request.getNewPassword() != null ? request.getNewPassword() : "";

        if (!PhoneUtils.isPhoneNumber(phoneInput) || otpInput.isEmpty() || newPassword.isEmpty()) {
            response.put("status", "ERROR");
            response.put("message", "Vui lòng nhập đầy đủ mã OTP và mật khẩu mới!");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        String passwordError = PasswordUtils.validateRawPassword(newPassword);
        if (passwordError != null) {
            response.put("status", "ERROR");
            response.put("message", passwordError);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        ResetOtpValidation validation = validateResetOtp(phoneInput, otpInput, true);
        if (validation.errorResponse() != null) {
            return validation.errorResponse();
        }

        User user = validation.user();
        long revokedAt = System.currentTimeMillis();
        user.setPassword(PasswordUtils.hash(newPassword));
        user.setTokenValidAfter(revokedAt);
        User savedUser = userRepository.save(user);

        User effectiveUser = savedUser != null ? savedUser : user;
        Long targetId = effectiveUser.getId() != null ? effectiveUser.getId() : user.getId();
        String role = effectiveUser.getRole() != null ? effectiveUser.getRole() : user.getRole();
        tokenService.invalidateUserTokens(targetId, revokedAt);
        String token = tokenService.generateToken(targetId, role);

        response.put("status", "SUCCESS");
        response.put("message", "Đặt lại mật khẩu và đăng nhập thành công!");
        response.put("token", token);
        response.put("user", effectiveUser);
        return ResponseEntity.ok(response);
    }

    private void purgeExpiredOtps() {
        long now = System.currentTimeMillis();
        otpStorage.entrySet().removeIf(e -> {
            OtpRecord r = e.getValue();
            return r == null || now > (r.verified ? r.verifiedUntil : r.expiresAt);
        });
    }

    private ResponseEntity<Map<String, Object>> verifyAndConsumeRegisterOtp(String storageKey, String otpInput) {
        final ResponseEntity<Map<String, Object>>[] error = new ResponseEntity[1];
        otpStorage.compute(storageKey, (k, record) -> evaluateOtpRecord(
                record, otpInput, false, true,
                "Chưa có yêu cầu gửi mã OTP hoặc mã đã hết hạn. Vui lòng nhận lại mã OTP!",
                "Mã OTP đã hết hạn (quá 3 phút), vui lòng gửi lại mã mới!",
                "Bạn đã nhập sai mã OTP quá 5 lần. Mã đã bị hủy vì lý do bảo mật, vui lòng gửi lại mã mới!",
                error));
        return error[0];
    }

    private OtpRecord evaluateOtpRecord(
            OtpRecord record,
            String otpInput,
            boolean allowVerifiedWindow,
            boolean consumeOnSuccess,
            String missingMsg,
            String expiredMsg,
            String maxFailMsg,
            ResponseEntity<Map<String, Object>>[] errorOut) {
        if (record == null) {
            errorOut[0] = errorResponse(HttpStatus.BAD_REQUEST, missingMsg);
            return null;
        }
        long now = System.currentTimeMillis();
        long expiry = (allowVerifiedWindow && record.verified) ? record.verifiedUntil : record.expiresAt;
        if (now > expiry) {
            errorOut[0] = errorResponse(HttpStatus.BAD_REQUEST, expiredMsg);
            return null;
        }
        if (!record.otpCode.equals(otpInput)) {
            record.failedAttempts++;
            if (record.failedAttempts >= MAX_OTP_ATTEMPTS) {
                errorOut[0] = errorResponse(HttpStatus.BAD_REQUEST, maxFailMsg);
                return null;
            }
            errorOut[0] = errorResponse(HttpStatus.BAD_REQUEST,
                    "Mã xác thực OTP không chính xác! Bạn còn " + (MAX_OTP_ATTEMPTS - record.failedAttempts) + " lần thử.");
            return record;
        }
        if (consumeOnSuccess) {
            return null;
        }
        record.failedAttempts = 0;
        record.verified = true;
        record.verifiedUntil = Math.max(record.expiresAt, now + OTP_EXPIRATION_MS);
        return record;
    }

    private ResetOtpValidation validateResetOtp(String phoneInput, String otpInput, boolean consumeOnSuccess) {
        if (!PhoneUtils.isPhoneNumber(phoneInput) || otpInput.isEmpty()) {
            return new ResetOtpValidation(null, null, null,
                    errorResponse(HttpStatus.BAD_REQUEST, "Vui lòng nhập đầy đủ số điện thoại và mã OTP!"));
        }

        Optional<User> userOpt = findUserByNormalizedPhone(phoneInput);
        if (userOpt.isEmpty()) {
            return new ResetOtpValidation(null, null, null,
                    errorResponse(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản!"));
        }

        User user = userOpt.get();
        if (PasswordUtils.isFirebaseOnlyAccount(user.getPassword())) {
            return new ResetOtpValidation(null, null, null,
                    errorResponse(HttpStatus.BAD_REQUEST, "Tài khoản này đăng nhập bằng Google nên không thể đổi mật khẩu tại đây. Vui lòng tự đổi mật khẩu trên tài khoản Google bên ngoài!"));
        }

        String key = "reset:" + PhoneUtils.normalizeVietnamPhone(user.getPhone());
        final ResponseEntity<Map<String, Object>>[] error = new ResponseEntity[1];
        final OtpRecord[] matched = new OtpRecord[1];
        otpStorage.compute(key, (k, record) -> {
            OtpRecord next = evaluateOtpRecord(
                    record, otpInput, true, consumeOnSuccess,
                    "Chưa có yêu cầu mã OTP hoặc mã đã được sử dụng!",
                    "Mã OTP đã hết hạn (quá 3 phút), vui lòng lấy lại mã mới!",
                    "Bạn đã nhập sai mã OTP quá 5 lần. Mã đã bị hủy vì lý do bảo mật, vui lòng lấy lại mã mới!",
                    error);
            if (error[0] == null) {
                matched[0] = record;
            }
            return next;
        });

        if (error[0] != null) {
            return new ResetOtpValidation(null, null, null, error[0]);
        }
        return new ResetOtpValidation(user, key, matched[0], null);
    }

    private ResponseEntity<Map<String, Object>> errorResponse(HttpStatus status, String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "ERROR");
        response.put("message", message);
        return ResponseEntity.status(status).body(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        tokenService.revokeHeader(authHeader);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "SUCCESS");
        response.put("message", "Đăng xuất thành công!");
        return ResponseEntity.ok(response);
    }

    // ==================== CÁC HÀM HỖ TRỢ GỬI SMS THẬT QUA TEXTBEE ====================

    private Optional<User> findUserByNormalizedPhone(String phoneInput) {
        java.util.List<String> variants = PhoneUtils.getPhoneVariants(phoneInput);
        if (variants.isEmpty()) return Optional.empty();
        Optional<User> direct = userRepository.findFirstByPhoneIn(variants);
        return direct != null ? direct : Optional.empty();
    }

    private void logOtpDispatch(String flowName, String maskedPhone, String otpCode, boolean gatewaySent) {
        System.out.println("[ARTIFEX SMS OTP] " + flowName
                + " | SDT: " + maskedPhone
                + " | TextBee: " + (gatewaySent ? "SENT" : "FAILED"));
        if (otpLogEnabled) {
            System.out.println("[ARTIFEX SMS OTP DEBUG] OTP (3 phut): " + otpCode);
        }
    }

    private String maskContactInfo(String contact) {
        if (contact == null || contact.length() < 5) return contact;
        if (contact.contains("@")) {
            int atIdx = contact.indexOf("@");
            if (atIdx <= 2) return "***" + contact.substring(atIdx);
            return contact.substring(0, 2) + "***" + contact.substring(atIdx);
        }
        return contact.substring(0, 3) + "***" + contact.substring(contact.length() - 3);
    }

    /**
     * Gửi tin nhắn SMS thật tới số điện thoại người dùng qua TextBee.dev
     * (Hoặc fallback in mã OTP ra console để các thành viên khác vẫn test được khi chưa có file .env TextBee).
     */
    protected boolean sendRealSmsViaGateway(String rawPhone, String otpCode, String customMessage) {
        String domesticPhone = PhoneUtils.toDomesticVietnamPhone(rawPhone);
        String smsContent = (customMessage != null && !customMessage.isBlank())
                ? customMessage
                : "[ARTIFEX PC] Ma xac thuc OTP cua ban la: " + otpCode + " (Hieu luc 3 phut). Tuyet doi khong chia se ma nay!";

        if (textBeeDeviceId == null || textBeeDeviceId.isBlank()
                || textBeeApiKey == null || textBeeApiKey.isBlank()) {
            System.out.println("[ARTIFEX SMS OTP LOCAL DEV] Chua cau hinh TEXTBEE_DEVICE_ID/TEXTBEE_API_KEY -> Dung ma OTP tren console cho "
                    + domesticPhone + ": " + otpCode);
            return true;
        }

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        try {
            String cleanDeviceId = textBeeDeviceId.trim();
            String cleanApiKey = textBeeApiKey.trim();
            String url = "https://api.textbee.dev/api/v1/gateway/devices/" + cleanDeviceId + "/send-sms";
            String jsonPayload = String.format(
                    "{\"recipients\":[\"%s\"],\"message\":\"%s\"}",
                    escapeJsonString(domesticPhone),
                    escapeJsonString(smsContent)
            );
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("x-api-key", cleanApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                System.out.println("[TextBee SMS Success] Da ban lenh gui SMS that toi so " + domesticPhone + " -> HTTP " + resp.statusCode());
                return true;
            }
            System.err.println("[TextBee SMS Error] HTTP " + resp.statusCode() + ": " + resp.body());
        } catch (Exception e) {
            System.err.println("[TextBee SMS Exception] " + e.getMessage());
        }

        return false;
    }

    private String escapeJsonString(String value) {
        if (value == null) return "";
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }

    protected boolean sendRealSmsViaGateway(String rawPhone, String otpCode) {
        return sendRealSmsViaGateway(rawPhone, otpCode, null);
    }
}
