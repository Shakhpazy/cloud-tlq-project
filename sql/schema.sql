-- Requires SQLite 3.37.0 or newer for STRICT tables.
-- Apply once to a new database for each Load invocation.
CREATE TABLE sales (
    order_id TEXT NOT NULL PRIMARY KEY
        CHECK (length(order_id) > 0 AND order_id NOT GLOB '*[^0-9]*'),
    region TEXT NOT NULL CHECK (length(region) > 0),
    country TEXT NOT NULL CHECK (length(country) > 0),
    item_type TEXT NOT NULL CHECK (length(item_type) > 0),
    sales_channel TEXT NOT NULL CHECK (sales_channel IN ('Online', 'Offline')),
    order_priority TEXT NOT NULL CHECK (order_priority IN ('C', 'H', 'M', 'L')),
    order_date TEXT NOT NULL CHECK (
        order_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'
        AND order_date BETWEEN '0001-01-01' AND '9999-12-31'
        AND date(order_date, '+0 days') IS NOT NULL
        AND date(order_date, '+0 days') = order_date
    ),
    ship_date TEXT NOT NULL CHECK (
        ship_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'
        AND ship_date BETWEEN '0001-01-01' AND '9999-12-31'
        AND date(ship_date, '+0 days') IS NOT NULL
        AND date(ship_date, '+0 days') = ship_date
        AND ship_date >= order_date
    ),
    units_sold INTEGER NOT NULL CHECK (units_sold >= 0),
    unit_price_cents INTEGER NOT NULL CHECK (unit_price_cents >= 0),
    unit_cost_cents INTEGER NOT NULL CHECK (unit_cost_cents >= 0),
    total_revenue_cents INTEGER NOT NULL CHECK (
        total_revenue_cents >= 0
        AND typeof(units_sold * unit_price_cents) = 'integer'
        AND total_revenue_cents = units_sold * unit_price_cents
    ),
    total_cost_cents INTEGER NOT NULL CHECK (
        total_cost_cents >= 0
        AND typeof(units_sold * unit_cost_cents) = 'integer'
        AND total_cost_cents = units_sold * unit_cost_cents
    ),
    total_profit_cents INTEGER NOT NULL CHECK (
        total_profit_cents = total_revenue_cents - total_cost_cents
    ),
    shipping_days INTEGER NOT NULL CHECK (
        shipping_days >= 0
        AND shipping_days = julianday(ship_date) - julianday(order_date)
    )
) STRICT;

PRAGMA user_version = 1;
