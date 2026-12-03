INSERT INTO projects (code,name,site,manager_subject,manager_name,customer_ref,customer_name,capacity,capacity_unit,start_date,deadline,status)
VALUES ('DEMO-ROOF','Pune rooftop installation','Pune, Maharashtra','dev-project-manager','Sample project manager',
        'DEMO-C01','Example Solar Cooperative',125,'KW',CURRENT_DATE,CURRENT_DATE + INTERVAL 25 DAY,'PLANNING')
ON DUPLICATE KEY UPDATE id = projects.id;

INSERT INTO project_activity (project_id,actor,detail)
SELECT p.id,'dev-sample','Created sample project.' FROM projects p WHERE p.code='DEMO-ROOF'
AND NOT EXISTS (SELECT 1 FROM project_activity a WHERE a.project_id=p.id);
