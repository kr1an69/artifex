package com.artifex.backend.controller;

import com.artifex.backend.entity.Order;
import com.artifex.backend.entity.OrderDetail;
import com.artifex.backend.entity.Product;
import com.artifex.backend.repository.OrderDetailRepository;
import com.artifex.backend.repository.OrderRepository;
import com.artifex.backend.repository.ProductRepository;
import com.artifex.backend.service.TokenService;
import com.artifex.backend.service.TokenService.TokenSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// Khai báo lớp này là REST Controller, mọi hàm sẽ trả về dữ liệu dạng JSON thay vì giao diện HTML
@RestController
// Thiết lập đường dẫn gốc (Base URL) cho các API lịch sử đơn hàng là /api/orders
@RequestMapping("/api/orders")
// Cho phép mọi nguồn (client Android, Postman) truy cập API mà không bị lỗi chặn CORS
@CrossOrigin(origins = "*")
public class OrderHistoryController {
    // OrderRepository để thao tác với table orders DB
    private final OrderRepository orderRepository;
    // OrderDetailRepository để get list sp của từng order
    private final OrderDetailRepository orderDetailRepository;
    // ProductRepository để hoàn trả tồn kho (stock) khi hủy đơn PENDING
    private final ProductRepository productRepository;
    // TokenService để xác thực Authorization header & chống IDOR (đồng bộ với OrderController)
    private final TokenService tokenService;

    @Autowired
    public OrderHistoryController(OrderRepository orderRepository,
                                  OrderDetailRepository orderDetailRepository,
                                  ProductRepository productRepository,
                                  TokenService tokenService) {
        this.orderRepository = orderRepository;
        this.orderDetailRepository = orderDetailRepository;
        this.productRepository = productRepository;
        this.tokenService = tokenService;
    }

    public OrderHistoryController(OrderRepository orderRepository,
                                  OrderDetailRepository orderDetailRepository,
                                  ProductRepository productRepository) {
        this(orderRepository, orderDetailRepository, productRepository, new TokenService());
    }

    public ResponseEntity<?> getOrderHistoryByUser(Long userId) {
        return getOrderHistoryByUser(userId, null);
    }

    // Đăng ký API HTTP GET tại đường dẫn: /api/orders/user/{userId}
    @GetMapping("/user/{userId}")
    public ResponseEntity<?> getOrderHistoryByUser(
            @PathVariable Long userId,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {

        ResponseEntity<Map<String, Object>> authError = verifyAuthorization(userId, authHeader);
        if (authError != null) {
            return authError;
        }

        // SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC (đơn mới nhất lên đầu)
        List<Order> orders = orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
        List<Map<String, Object>> responseList = new ArrayList<>();

        for (Order order : orders) {
            responseList.add(toOrderMap(order));
        }

        return ResponseEntity.ok(responseList);
    }

    public ResponseEntity<Map<String, Object>> cancelOrder(Long orderId) {
        return cancelOrder(orderId, null);
    }

    // Đăng ký API HTTP PUT tại đường dẫn: /api/orders/{orderId}/cancel
    // Đánh dấu @Transactional để đảm bảo cập nhật trạng thái đơn và hoàn trả tồn kho diễn ra nguyên tử (all-or-nothing)
    @PutMapping("/{orderId}/cancel")
    @Transactional
    public ResponseEntity<Map<String, Object>> cancelOrder(
            @PathVariable Long orderId,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {

        Optional<Order> optionalOrder = orderRepository.findById(orderId);
        if (optionalOrder.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng với ID: " + orderId);
        }

        Order order = optionalOrder.get();

        // Xác thực chủ sở hữu đơn hàng nếu client gửi kèm Authorization header (chống IDOR)
        Long ownerId = order.getUser() != null ? order.getUser().getId() : null;
        ResponseEntity<Map<String, Object>> authError = verifyAuthorization(ownerId, authHeader);
        if (authError != null) {
            return authError;
        }

        // Chỉ cho phép hủy khi đơn đang chờ xác nhận (PENDING)
        if (!"PENDING".equalsIgnoreCase(order.getStatus())) {
            return error(
                    HttpStatus.BAD_REQUEST,
                    "Chỉ có thể hủy đơn hàng đang ở trạng thái PENDING. Trạng thái hiện tại: " + order.getStatus()
            );
        }

        // Hoàn trả số lượng tồn kho cho từng linh kiện trong đơn hàng (đồng bộ với cơ chế trừ kho của OrderController)
        List<OrderDetail> details = orderDetailRepository.findByOrderId(order.getId());
        for (OrderDetail detail : details) {
            Product product = detail.getProduct();
            if (product != null && detail.getQuantity() != null && detail.getQuantity() > 0) {
                int currentStock = product.getStock() != null ? product.getStock() : 0;
                product.setStock(currentStock + detail.getQuantity());
                productRepository.save(product);
            }
        }

        // Đổi trạng thái và lưu xuống MySQL
        order.setStatus("CANCELLED");
        Order updatedOrder = orderRepository.save(order);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "SUCCESS");
        response.put("message", "Hủy đơn hàng thành công!");
        response.put("order", toOrderMap(updatedOrder));
        return ResponseEntity.ok(response);
    }

    /**
     * Xác thực token nếu client gửi kèm Authorization header để chống IDOR.
     * Nếu không có header (chế độ Loose Coupling test Postman độc lập), vẫn cho phép đi tiếp.
     */
    private ResponseEntity<Map<String, Object>> verifyAuthorization(Long targetUserId, String authHeader) {
        if (authHeader == null || authHeader.isBlank()) {
            return null;
        }
        TokenSession session = tokenService != null ? tokenService.validateHeader(authHeader) : null;
        if (session == null) {
            return error(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ hoặc đã hết hạn");
        }
        boolean isOwner = targetUserId != null && session.getUserId().equals(targetUserId);
        boolean isAdmin = "ADMIN".equalsIgnoreCase(session.getRole());
        if (!isOwner && !isAdmin) {
            return error(HttpStatus.FORBIDDEN, "Không có quyền truy cập hoặc thao tác trên đơn hàng của tài khoản khác");
        }
        return null;
    }

    // Đóng gói qua Map để tránh lỗi serialize Hibernate LAZY proxy (ByteBuddyInterceptor)
    private Map<String, Object> toOrderMap(Order order) {
        List<OrderDetail> details = orderDetailRepository.findByOrderId(order.getId());
        List<Map<String, Object>> itemList = new ArrayList<>();

        for (OrderDetail detail : details) {
            Map<String, Object> itemMap = new LinkedHashMap<>();
            itemMap.put("id", detail.getId());
            itemMap.put("product", detail.getProduct());
            itemMap.put("quantity", detail.getQuantity());
            itemMap.put("unitPrice", detail.getUnitPrice());
            itemList.add(itemMap);
        }

        Map<String, Object> orderMap = new LinkedHashMap<>();
        orderMap.put("id", order.getId());
        orderMap.put("userId", order.getUser() != null ? order.getUser().getId() : null);
        orderMap.put("totalPrice", order.getTotalPrice());
        orderMap.put("status", order.getStatus());
        orderMap.put("receiverName", order.getReceiverName());
        orderMap.put("receiverPhone", order.getReceiverPhone());
        orderMap.put("shippingAddress", order.getShippingAddress());
        orderMap.put("createdAt", order.getCreatedAt());
        orderMap.put("items", itemList);
        return orderMap;
    }

    private ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ERROR");
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
    }
}
