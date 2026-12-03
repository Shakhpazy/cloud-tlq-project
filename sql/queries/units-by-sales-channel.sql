SELECT
    sales_channel,
    SUM(units_sold) AS total_units_sold
FROM sales
GROUP BY sales_channel
ORDER BY sales_channel COLLATE BINARY;
