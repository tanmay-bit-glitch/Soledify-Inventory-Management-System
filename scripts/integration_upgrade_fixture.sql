INSERT INTO warehouses (code,name,address,city,region,postal_code,country)
VALUES ('UPGRADE-W','Upgrade test warehouse','Example Road','Pune','Maharashtra','411010','India');

INSERT INTO warehouse_locations(warehouse_id,parent_id,code,name,kind)
VALUES (1,NULL,'UP-Z','Upgrade zone','ZONE'),(1,1,'UP-R','Upgrade rack','RACK'),(1,2,'UP-B','Upgrade bin','BIN');

INSERT INTO categories(name) VALUES ('Upgrade material');
INSERT INTO products(category_id,name) VALUES (1,'Upgrade solar module');
INSERT INTO product_variants(product_id,sku,inventory_unit) VALUES (1,'UPGRADE-SKU','each');

INSERT INTO warehouse_inventory_positions(warehouse_id,location_id,variant_id,physical,unavailable,reserved)
VALUES (1,3,1,20,2,4);
INSERT INTO warehouse_stock_movements(position_id,movement_type,quantity_delta,reference,actor,occurred_at)
VALUES (1,'PROJECT_DISPATCH',-2,'PD-1','upgrade-test',CURRENT_TIMESTAMP-INTERVAL 1 DAY);

INSERT INTO projects(code,name,site,manager_subject,manager_name,capacity,capacity_unit,start_date,deadline,status)
VALUES ('UPGRADE-P','Upgrade test project','Example site','upgrade-test','Upgrade test manager',10,'KW',
        CURRENT_DATE,CURRENT_DATE+INTERVAL 30 DAY,'PLANNING');
INSERT INTO project_bom(project_id,variant_id,required_quantity,reserved_quantity,dispatched_quantity,preferred_warehouse_id,
                        required_by,critical)
VALUES (1,1,10,4,2,1,CURRENT_DATE+INTERVAL 10 DAY,TRUE);
INSERT INTO stock_reservations(project_id,bom_id,position_id,warehouse_id,quantity,status,owner,expires_at)
VALUES (1,1,1,1,4,'ACTIVE','upgrade-test',UTC_TIMESTAMP(6)+INTERVAL 1 DAY);
INSERT INTO material_allocations(project_id,reservation_id,quantity,dispatched_quantity,status,owner)
VALUES (1,1,5,2,'ALLOCATED','upgrade-test');

INSERT INTO material_dispatches(project_id,warehouse_id,destination,reference,actor)
VALUES (1,1,'Example site','UPGRADE-SHIPMENT','upgrade-test');

INSERT INTO material_dispatch_items(dispatch_id,allocation_id,sku,material,bin,unit,quantity)
VALUES (1,1,'UPGRADE-SKU','Upgrade solar module','UP-B','each',2);
