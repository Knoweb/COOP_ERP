-- W5-15 & W5-16: Revoke EXECUTE on inventory.apply_lot_reprice from PUBLIC and app_rw
REVOKE ALL ON FUNCTION inventory.apply_lot_reprice(uuid, uuid, numeric) FROM PUBLIC;
REVOKE ALL ON FUNCTION inventory.apply_lot_reprice(uuid, uuid, numeric) FROM app_rw;
