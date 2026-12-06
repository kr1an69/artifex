package com.artifex.app.ui.ai;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.artifex.app.R;
import com.artifex.app.api.ApiService;
import com.artifex.app.api.RetrofitClient;
import com.artifex.app.data.local.AppDatabase;
import com.artifex.app.data.local.CartDao;
import com.artifex.app.data.local.CartItem;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputEditText;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class AiAdvisorBottomSheet extends BottomSheetDialogFragment {

    private ChipGroup chipGroupBudget;
    private ChipGroup chipGroupUsage;
    private TextInputEditText etAiNote;
    private MaterialButton btnConsultAi;
    private MaterialButton btnCloseAiSheet;
    private MaterialButton btnAddBuildToCart;
    private LinearLayout layoutAiLoading;
    private MaterialCardView cardAiResult;
    private TextView tvAiSourceBadge;
    private TextView tvAiResultTitle;
    private TextView tvAiSummary;
    private TextView tvAiCompatibility;
    private TextView tvAiTotalPrice;
    private TextView tvAiBudgetStatus;
    private RecyclerView rvAiProducts;

    private AiProductAdapter productAdapter;
    private ApiService apiService;
    private ExecutorService cartExecutor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private List<AiConsultResponse.RecommendedProductItem> currentProducts = new ArrayList<>();

    public static AiAdvisorBottomSheet newInstance() {
        return new AiAdvisorBottomSheet();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottom_sheet_ai_advisor, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        apiService = RetrofitClient.getApiService();
        cartExecutor = Executors.newSingleThreadExecutor();

        bindViews(view);
        setupRecyclerView();
        setupActions();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() instanceof BottomSheetDialog) {
            BottomSheetDialog dialog = (BottomSheetDialog) getDialog();
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (cartExecutor != null && !cartExecutor.isShutdown()) {
            cartExecutor.shutdown();
        }
    }

    private void bindViews(View view) {
        chipGroupBudget = view.findViewById(R.id.chipGroupBudget);
        chipGroupUsage = view.findViewById(R.id.chipGroupUsage);
        etAiNote = view.findViewById(R.id.etAiNote);
        btnConsultAi = view.findViewById(R.id.btnConsultAi);
        btnCloseAiSheet = view.findViewById(R.id.btnCloseAiSheet);
        btnAddBuildToCart = view.findViewById(R.id.btnAddBuildToCart);
        layoutAiLoading = view.findViewById(R.id.layoutAiLoading);
        cardAiResult = view.findViewById(R.id.cardAiResult);
        tvAiSourceBadge = view.findViewById(R.id.tvAiSourceBadge);
        tvAiResultTitle = view.findViewById(R.id.tvAiResultTitle);
        tvAiSummary = view.findViewById(R.id.tvAiSummary);
        tvAiCompatibility = view.findViewById(R.id.tvAiCompatibility);
        tvAiTotalPrice = view.findViewById(R.id.tvAiTotalPrice);
        tvAiBudgetStatus = view.findViewById(R.id.tvAiBudgetStatus);
        rvAiProducts = view.findViewById(R.id.rvAiProducts);
    }

    private void setupRecyclerView() {
        productAdapter = new AiProductAdapter();
        rvAiProducts.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvAiProducts.setAdapter(productAdapter);
    }

    private void setupActions() {
        btnCloseAiSheet.setOnClickListener(v -> dismiss());
        btnConsultAi.setOnClickListener(v -> requestAiConsultation());
        btnAddBuildToCart.setOnClickListener(v -> addRecommendedBuildToCart());
    }

    private long getSelectedBudget() {
        int checkedId = chipGroupBudget.getCheckedChipId();
        if (checkedId == R.id.chipBudget15) return 15_000_000L;
        if (checkedId == R.id.chipBudget35) return 35_000_000L;
        if (checkedId == R.id.chipBudget50) return 50_000_000L;
        return 25_000_000L;
    }

    private String getSelectedUsage() {
        int checkedId = chipGroupUsage.getCheckedChipId();
        if (checkedId == R.id.chipUsageDesign) return "Đồ họa / Render";
        if (checkedId == R.id.chipUsageOffice) return "Văn phòng / Lập trình";
        return "Gaming";
    }

    private void setLoadingState(boolean loading) {
        if (!isAdded()) return;
        btnConsultAi.setEnabled(!loading);
        btnConsultAi.setText(loading ? "Đang tư vấn..." : "Tư vấn Build PC ngay");
        layoutAiLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void requestAiConsultation() {
        long budget = getSelectedBudget();
        String usage = getSelectedUsage();
        String note = etAiNote.getText() != null ? etAiNote.getText().toString().trim() : "";

        setLoadingState(true);

        AiConsultRequest request = new AiConsultRequest(budget, usage, note);
        apiService.consultPcBuild(request).enqueue(new Callback<AiConsultResponse>() {
            @Override
            public void onResponse(@NonNull Call<AiConsultResponse> call, @NonNull Response<AiConsultResponse> response) {
                if (!isAdded()) return;
                setLoadingState(false);

                if (response.isSuccessful() && response.body() != null) {
                    renderResult(response.body());
                } else {
                    Toast.makeText(requireContext(), "Không thể nhận tư vấn (HTTP " + response.code() + ")", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<AiConsultResponse> call, @NonNull Throwable t) {
                if (!isAdded()) return;
                setLoadingState(false);
                Toast.makeText(requireContext(), "Lỗi kết nối máy chủ AI: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void renderResult(AiConsultResponse data) {
        cardAiResult.setVisibility(View.VISIBLE);

        boolean isGemini = "GEMINI".equalsIgnoreCase(data.getSource());
        if (isGemini) {
            tvAiSourceBadge.setText("✨ Google Gemini AI (" + data.getModelUsed() + ")");
            tvAiSourceBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.artifex_primary));
        } else {
            tvAiSourceBadge.setText("⚡ Gợi ý nhanh Artifex (Chế độ dự phòng)");
            tvAiSourceBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.artifex_accent));
        }

        tvAiResultTitle.setText(data.getTitle() != null ? data.getTitle() : "Cấu hình PC đề xuất");
        tvAiSummary.setText(data.getSummary() != null ? data.getSummary() : "");
        tvAiCompatibility.setText("Kiểm tra tương thích: " + (data.getCompatibilityNote() != null ? data.getCompatibilityNote() : "Tương thích tiêu chuẩn"));
        tvAiTotalPrice.setText(formatVnd(data.getTotalPrice()));

        if (data.isWithinBudget()) {
            tvAiBudgetStatus.setText("✓ Trong ngân sách " + formatVnd(data.getBudget()));
            tvAiBudgetStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.artifex_success));
        } else {
            tvAiBudgetStatus.setText("Vượt ngân sách " + formatVnd(data.getBudget()));
            tvAiBudgetStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.artifex_accent));
        }

        currentProducts = data.getRecommendedProducts() != null ? data.getRecommendedProducts() : new ArrayList<>();
        productAdapter.setItems(currentProducts);
        btnAddBuildToCart.setEnabled(!currentProducts.isEmpty());
    }

    private void addRecommendedBuildToCart() {
        if (currentProducts == null || currentProducts.isEmpty() || !isAdded()) return;

        btnAddBuildToCart.setEnabled(false);
        final List<AiConsultResponse.RecommendedProductItem> snapshot = new ArrayList<>(currentProducts);
        final android.content.Context appContext = requireContext().getApplicationContext();

        cartExecutor.execute(() -> {
            try {
                CartDao cartDao = AppDatabase.getInstance(appContext).cartDao();
                for (AiConsultResponse.RecommendedProductItem item : snapshot) {
                    int prodId = (int) item.getId();
                    CartItem existing = cartDao.findByProductId(prodId);
                    if (existing != null) {
                        cartDao.updateQuantity(prodId, existing.getQuantity() + 1);
                    } else {
                        cartDao.insert(new CartItem(
                                prodId,
                                item.getName(),
                                item.getPrice(),
                                1,
                                item.getImageUrl() != null ? item.getImageUrl() : ""
                        ));
                    }
                }

                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    Toast.makeText(
                            requireContext(),
                            "Đã thêm " + snapshot.size() + " linh kiện vào giỏ hàng!",
                            Toast.LENGTH_SHORT
                    ).show();

                    if (getActivity() != null) {
                        BottomNavigationView nav = getActivity().findViewById(R.id.bottom_navigation);
                        if (nav != null) {
                            nav.setSelectedItemId(R.id.nav_cart);
                        }
                    }
                    dismiss();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    btnAddBuildToCart.setEnabled(true);
                    Toast.makeText(requireContext(), "Không thể thêm vào giỏ: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private String formatVnd(double amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.getDefault());
        symbols.setGroupingSeparator('.');
        DecimalFormat df = new DecimalFormat("#,###", symbols);
        return df.format(Math.round(amount)) + " đ";
    }
}
