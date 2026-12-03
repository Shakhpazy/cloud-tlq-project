SELECT
    region,
    COUNT(*) AS order_count,
    SUM(total_revenue_cents) AS total_revenue_cents,
    SUM(total_profit_cents) AS total_profit_cents
FROM sales
GROUP BY region
ORDER BY region COLLATE BINARY;
