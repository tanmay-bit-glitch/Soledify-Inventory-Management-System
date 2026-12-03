INSERT INTO product_variants (product_id,sku,inventory_unit)
SELECT product_id,'DEMO-PV550-ALT','each' FROM product_variants source WHERE source.sku='DEMO-PV550'
ON DUPLICATE KEY UPDATE id=product_variants.id;

INSERT INTO bom_material_profiles (variant_id,specifications,compatibility_group)
SELECT id,'550 W mono; 41.8 Vmp; 49.9 Voc; 13.16 A Imp; 2278 × 1134 mm; MC4 connector; development example',
       'DEMO-PV550-EXACT'
FROM product_variants WHERE sku IN ('DEMO-PV550','DEMO-PV550-ALT')
ON DUPLICATE KEY UPDATE variant_id=bom_material_profiles.variant_id;

INSERT INTO bom_material_profiles (variant_id,specifications)
SELECT id,'6 mm² single-core copper DC cable; 1.5 kV DC; development example'
FROM product_variants WHERE sku='DEMO-CAB6'
ON DUPLICATE KEY UPDATE variant_id=bom_material_profiles.variant_id;

INSERT INTO project_bom (project_id,variant_id,required_quantity,preferred_warehouse_id,required_by,critical,remarks)
SELECT p.id,v.id,240,w.id,p.deadline,TRUE,'Development example'
FROM projects p JOIN product_variants v ON v.sku='DEMO-PV550'
JOIN warehouses w ON w.code='DEMO-PNQ' WHERE p.code='DEMO-ROOF'
ON DUPLICATE KEY UPDATE id=project_bom.id;
