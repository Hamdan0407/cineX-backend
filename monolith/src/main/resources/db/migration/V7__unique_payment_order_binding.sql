-- Fail migration if historical duplicates exist; never silently delete financial data.
CREATE UNIQUE INDEX IF NOT EXISTS ux_booking_order_id ON booking(order_id);
