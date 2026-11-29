package com.artifex.backend.controller;

import com.artifex.backend.entity.Order;
import com.artifex.backend.entity.OrderDetail;
import com.artifex.backend.entity.Product;
import com.artifex.backend.entity.User;
import com.artifex.backend.repository.OrderDetailRepository;
import com.artifex.backend.repository.OrderRepository;
import com.artifex.backend.repository.ProductRepository;
import com.artifex.backend.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test cho OrderHistoryController (Lịch sử & Hủy đơn hàng - Phụ trách: Bạn 5).
 */
class OrderHistoryControllerTest {

    private OrderRepository orderRepository;
    private OrderDetailRepository orderDetailRepository;
    private ProductRepository productRepository;
    private TokenService tokenService;
    private OrderHistoryController controller;

    @BeforeEach
    void setup() {
        orderRepository = mock(OrderRepository.class);
        orderDetailRepository = mock(OrderDetailRepository.class);
        productRepository = mock(ProductRepository.class);
        tokenService = new TokenService();
        controller = new OrderHistoryController(
                orderRepository, orderDetailRepository, productRepository, tokenService
        );
    }

    @Test
    void getOrderHistoryReturnsOrdersForAuthorizedUser() {
        User user = User.builder().id(1L).username("nguyenvana").build();
        Order order = Order.builder()
                .id(10L)
                .user(user)
                .totalPrice(new BigDecimal("7890000"))
                .status("PENDING")
                .receiverName("Nguyễn Văn A")
                .receiverPhone("0901234567")
                .shippingAddress("TP. Thủ Đức, TP.HCM")
                .build();

        when(orderRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(order));
        when(orderDetailRepository.findByOrderId(10L)).thenReturn(List.of());

        String token = tokenService.generateToken(1L, "USER");
        ResponseEntity<?> response = controller.getOrderHistoryByUser(1L, "Bearer " + token);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> orders = (List<Map<String, Object>>) response.getBody();
        assertEquals(1, orders.size());
        assertEquals(10L, orders.get(0).get("id"));
        assertEquals("PENDING", orders.get(0).get("status"));
    }

    @Test
    void getOrderHistoryBlocksInvalidTokenAndCrossUserIdor() {
        ResponseEntity<?> invalidResp = controller.getOrderHistoryByUser(1L, "Bearer bad.token");
        assertEquals(HttpStatus.UNAUTHORIZED, invalidResp.getStatusCode());

        String user1Token = tokenService.generateToken(1L, "USER");
        ResponseEntity<?> forbiddenResp = controller.getOrderHistoryByUser(2L, "Bearer " + user1Token);
        assertEquals(HttpStatus.FORBIDDEN, forbiddenResp.getStatusCode());
        verify(orderRepository, never()).findByUserIdOrderByCreatedAtDesc(any());
    }

    @Test
    void cancelPendingOrderUpdatesStatusAndRestoresStock() {
        User user = User.builder().id(1L).username("nguyenvana").build();
        Product cpu = Product.builder().id(1L).name("Intel Core i5-13600K").stock(8).build();
        Order order = Order.builder()
                .id(10L)
                .user(user)
                .totalPrice(new BigDecimal("15780000"))
                .status("PENDING")
                .build();
        OrderDetail detail = OrderDetail.builder()
                .id(100L)
                .order(order)
                .product(cpu)
                .quantity(2)
                .unitPrice(new BigDecimal("7890000"))
                .build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(orderDetailRepository.findByOrderId(10L)).thenReturn(List.of(detail));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        String token = tokenService.generateToken(1L, "USER");
        ResponseEntity<Map<String, Object>> response = controller.cancelOrder(10L, "Bearer " + token);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("SUCCESS", response.getBody().get("status"));
        assertEquals("CANCELLED", order.getStatus());
        assertEquals(10, cpu.getStock());

        verify(productRepository).save(cpu);
        verify(orderRepository).save(order);
    }

    @Test
    void cancelOrderRejectsNonPendingStatusAndCrossUserIdor() {
        User user2 = User.builder().id(2L).username("nguyenvanb").build();
        Order shippingOrder = Order.builder().id(20L).user(user2).status("SHIPPING").build();

        when(orderRepository.findById(20L)).thenReturn(Optional.of(shippingOrder));

        // User 1 cố hủy đơn của User 2 -> 403 Forbidden
        String user1Token = tokenService.generateToken(1L, "USER");
        ResponseEntity<Map<String, Object>> forbiddenResp = controller.cancelOrder(20L, "Bearer " + user1Token);
        assertEquals(HttpStatus.FORBIDDEN, forbiddenResp.getStatusCode());

        // Chính chủ User 2 nhưng đơn đang SHIPPING -> 400 Bad Request
        String user2Token = tokenService.generateToken(2L, "USER");
        ResponseEntity<Map<String, Object>> badReqResp = controller.cancelOrder(20L, "Bearer " + user2Token);
        assertEquals(HttpStatus.BAD_REQUEST, badReqResp.getStatusCode());
        verify(orderRepository, never()).save(any());
        verify(productRepository, never()).save(any());
    }

    @Test
    void cancelOrderReturnsNotFoundWhenMissing() {
        when(orderRepository.findById(999L)).thenReturn(Optional.empty());
        ResponseEntity<Map<String, Object>> response = controller.cancelOrder(999L);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
