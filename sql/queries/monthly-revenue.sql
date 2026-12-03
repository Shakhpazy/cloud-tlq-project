-- Months are based on Order Date, not Ship Date.
SELECT
    substr(order_date, 1, 7) AS order_month,
    COUNT(*) AS order_count,
    SUM(total_revenue_cents) AS total_revenue_cents
FROM sales
GROUP BY substr(order_date, 1, 7)
ORDER BY order_month COLLATE BINARY;
