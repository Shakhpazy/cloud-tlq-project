SELECT
    item_type,
    SUM(units_sold) AS total_units_sold,
    SUM(total_revenue_cents) AS total_revenue_cents,
    SUM(total_profit_cents) AS total_profit_cents
FROM sales
GROUP BY item_type
ORDER BY item_type COLLATE BINARY;
