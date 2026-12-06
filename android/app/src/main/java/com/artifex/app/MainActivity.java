package com.artifex.app;

import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.artifex.app.ui.ai.AiAdvisorBottomSheet;
import com.artifex.app.ui.auth.AuthFragment;
import com.artifex.app.ui.auth.SharedPrefManager;
import com.artifex.app.ui.cart.CartFragment;
import com.artifex.app.ui.catalog.CatalogFragment;
import com.artifex.app.ui.detail.DetailFragment;
import com.artifex.app.ui.store.StoreFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;

public class MainActivity extends AppCompatActivity {

    private BottomNavigationView bottomNavigationView;
    private ExtendedFloatingActionButton fabAiAdvisor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        // Khởi tạo sớm SharedPrefManager để các Interceptor & Fragment luôn có token xác thực
        SharedPrefManager.getInstance(getApplicationContext());

        bottomNavigationView = findViewById(R.id.bottom_navigation);
        fabAiAdvisor = findViewById(R.id.fab_ai_advisor);

        if (fabAiAdvisor != null) {
            fabAiAdvisor.setOnClickListener(v -> {
                if (getSupportFragmentManager().findFragmentByTag("AiAdvisorBottomSheet") == null) {
                    AiAdvisorBottomSheet.newInstance()
                            .show(getSupportFragmentManager(), "AiAdvisorBottomSheet");
                }
            });
        }

        // Tự động ẩn/hiện nút AI theo Fragment thực sự đang hiển thị (kể cả khi mở Detail từ Catalog hoặc bấm Back)
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment f) {
                        if (f.getId() == R.id.fragment_container && fabAiAdvisor != null) {
                            fabAiAdvisor.setVisibility(f instanceof CatalogFragment ? View.VISIBLE : View.GONE);
                        }
                    }
                }, false);

        // Xử lý Window Insets cho EdgeToEdge (Status bar & Navigation bar)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            bottomNavigationView.setPadding(0, 0, 0, systemBars.bottom);
            return insets;
        });

        // Thiết lập sự kiện chuyển tab
        bottomNavigationView.setOnItemSelectedListener(item -> {
            Fragment selectedFragment = null;
            int itemId = item.getItemId();

            if (itemId == R.id.nav_catalog) {
                selectedFragment = new CatalogFragment();
            } else if (itemId == R.id.nav_store) {
                selectedFragment = new StoreFragment();
            } else if (itemId == R.id.nav_cart) {
                selectedFragment = new CartFragment();
            } else if (itemId == R.id.nav_detail) {
                selectedFragment = new DetailFragment();
            } else if (itemId == R.id.nav_auth) {
                selectedFragment = new AuthFragment();
            }

            if (fabAiAdvisor != null) {
                fabAiAdvisor.setVisibility(itemId == R.id.nav_catalog ? View.VISIBLE : View.GONE);
            }

            if (selectedFragment != null) {
                loadFragment(selectedFragment);
                return true;
            }
            return false;
        });

        // Khởi tạo màn hình mặc định là Catalog (Bạn 2) khi vừa mở app
        if (savedInstanceState == null) {
            bottomNavigationView.setSelectedItemId(R.id.nav_catalog);
        }
    }

    private void loadFragment(Fragment fragment) {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
    }
}
