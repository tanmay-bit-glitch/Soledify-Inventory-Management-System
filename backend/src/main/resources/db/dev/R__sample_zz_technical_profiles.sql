INSERT INTO product_variants (product_id,sku,inventory_unit)
SELECT source.product_id,'DEMO-PV550-CONNECTOR-X','each' FROM product_variants source WHERE source.sku='DEMO-PV550'
ON DUPLICATE KEY UPDATE id=product_variants.id;

INSERT INTO product_technical_profiles (variant_id,family,manufacturer,specifications,unit_price,currency)
SELECT id,'PV_MODULE',
    CASE WHEN sku='DEMO-PV550' THEN 'Sample Solar A' ELSE 'Sample Solar B' END,
    JSON_OBJECT(
        'ratedPowerW',550,'operatingVoltageV',41.8,'openCircuitVoltageV',49.9,
        'operatingCurrentA',13.16,'shortCircuitCurrentA',13.9,
        'lengthMm',2278,'widthMm',1134,'depthMm',35,
        'connector',IF(sku='DEMO-PV550-CONNECTOR-X','Sample-X','MC4'),
        'inverterCompatibility','DEMO-STRING-PROFILE-A',
        'efficiencyPercent',IF(sku='DEMO-PV550',21.3,21.4),
        'warrantyYears',IF(sku='DEMO-PV550',25,30),
        'certifications',JSON_ARRAY('IEC 61215','IEC 61730')
    ),
    IF(sku='DEMO-PV550',8950,8750),'INR'
FROM product_variants WHERE sku IN ('DEMO-PV550','DEMO-PV550-ALT','DEMO-PV550-CONNECTOR-X')
ON DUPLICATE KEY UPDATE variant_id=product_technical_profiles.variant_id;

INSERT INTO product_technical_profiles (variant_id,family,manufacturer,specifications,unit_price,currency)
SELECT id,'INVERTER','Sample Inverters',
    JSON_OBJECT('ratedPowerW',10000,'maxInputVoltageV',1000,'mpptMinVoltageV',180,'mpptMaxVoltageV',850,
        'inputCurrentA',16,'acVoltageV',400,'acPhases',3,'lengthMm',550,'widthMm',400,'depthMm',180,
        'connector','MC4','inverterCompatibility','DEMO-STRING-PROFILE-A','efficiencyPercent',98.2,
        'warrantyYears',10,'certifications',JSON_ARRAY('IEC 62109')),64500,'INR'
FROM product_variants WHERE sku='DEMO-INV10'
ON DUPLICATE KEY UPDATE variant_id=product_technical_profiles.variant_id;

INSERT INTO product_technical_profiles (variant_id,family,manufacturer,specifications,unit_price,currency)
SELECT id,'DC_CABLE','Sample Cabling',
    JSON_OBJECT('voltageRatingV',1500,'currentRatingA',70,'crossSectionMm2',6,'outerDiameterMm',6.2,
        'conductor','Copper','connector','Unterminated','certifications',JSON_ARRAY('IEC 62930'),
        'warrantyYears',5),39,'INR'
FROM product_variants WHERE sku='DEMO-CAB6'
ON DUPLICATE KEY UPDATE variant_id=product_technical_profiles.variant_id;

INSERT INTO warehouse_inventory_positions(warehouse_id,location_id,variant_id,physical,unavailable,reserved,unit_cost)
SELECT w.id,b.id,v.id,30,2,3,8750
FROM warehouses w JOIN warehouse_locations b ON b.warehouse_id=w.id AND b.code='BIN-01'
JOIN product_variants v ON v.sku='DEMO-PV550-ALT' WHERE w.code='DEMO-NSK'
ON DUPLICATE KEY UPDATE id=warehouse_inventory_positions.id;
