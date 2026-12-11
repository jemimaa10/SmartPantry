-- One pantry row per (ingredient, expiry date) batch instead of per ingredient,
-- so fresh stock is no longer merged into an expired row.
-- The new index is created first: MySQL needs an index on user_id for its foreign key.
CREATE INDEX `pantry_items_user_id_ingredient_id_idx` ON `pantry_items`(`user_id`, `ingredient_id`);

DROP INDEX `pantry_items_user_id_ingredient_id_key` ON `pantry_items`;
