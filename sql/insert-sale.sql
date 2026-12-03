INSERT INTO sales (
    order_id, region, country, item_type, sales_channel, order_priority,
    order_date, ship_date, units_sold, unit_price_cents, unit_cost_cents,
    total_revenue_cents, total_cost_cents, total_profit_cents, shipping_days
) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
