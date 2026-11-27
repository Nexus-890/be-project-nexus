-- Unknown purchase costs require seller input. Preserve NULL rather than inventing historical costs.
-- This also covers the V4 demo SKUs on a fresh database; the seller can edit and republish them.
UPDATE products p
SET status = 'INACTIVE', updated_at = now()
WHERE p.status = 'ACTIVE' AND p.deleted_at IS NULL
  AND EXISTS (
      SELECT 1 FROM skus s
      WHERE s.product_id = p.id AND s.status = 'ACTIVE' AND s.cost_price IS NULL
  );
