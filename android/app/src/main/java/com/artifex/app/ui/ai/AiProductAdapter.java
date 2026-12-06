package com.artifex.app.ui.ai;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.artifex.app.R;
import com.bumptech.glide.Glide;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AiProductAdapter extends RecyclerView.Adapter<AiProductAdapter.ProductViewHolder> {

    private final List<AiConsultResponse.RecommendedProductItem> items = new ArrayList<>();

    public void setItems(List<AiConsultResponse.RecommendedProductItem> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ProductViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_ai_recommended_product, parent, false);
        return new ProductViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ProductViewHolder holder, int position) {
        AiConsultResponse.RecommendedProductItem item = items.get(position);
        holder.tvCategory.setText(item.getCategoryName() != null ? item.getCategoryName().toUpperCase(Locale.ROOT) : "LINH KIỆN");
        holder.tvName.setText(item.getName());
        holder.tvPrice.setText(formatVnd(item.getPrice()));
        holder.tvStock.setText("Còn " + item.getStock());

        if (item.getImageUrl() != null && !item.getImageUrl().trim().isEmpty()) {
            Glide.with(holder.itemView.getContext())
                    .load(item.getImageUrl().trim())
                    .placeholder(R.drawable.ic_nav_detail)
                    .error(R.drawable.ic_nav_detail)
                    .centerCrop()
                    .into(holder.imgProduct);
        } else {
            holder.imgProduct.setImageResource(R.drawable.ic_nav_detail);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private String formatVnd(double amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.getDefault());
        symbols.setGroupingSeparator('.');
        DecimalFormat df = new DecimalFormat("#,###", symbols);
        return df.format(Math.round(amount)) + " đ";
    }

    static class ProductViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgProduct;
        final TextView tvCategory;
        final TextView tvName;
        final TextView tvPrice;
        final TextView tvStock;

        ProductViewHolder(@NonNull View itemView) {
            super(itemView);
            imgProduct = itemView.findViewById(R.id.imgAiProduct);
            tvCategory = itemView.findViewById(R.id.tvAiProductCategory);
            tvName = itemView.findViewById(R.id.tvAiProductName);
            tvPrice = itemView.findViewById(R.id.tvAiProductPrice);
            tvStock = itemView.findViewById(R.id.tvAiProductStock);
        }
    }
}
