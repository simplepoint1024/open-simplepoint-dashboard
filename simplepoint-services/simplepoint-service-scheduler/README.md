# simplepoint-service-scheduler

Standalone microservice host for the SimplePoint Unified Scheduler Center (`scheduler` + `scheduler-http` + `simplepoint-scheduler` Module Federation remote).

- Default HTTP port: `2668`
- Gateway route prefix: `/scheduler/**` (`StripPrefix=1`, SPA document navigation forwarded to host `index.html`)
- Schema provisioning: Apply `simplepoint-plugin-scheduler-migrations` through `simplepoint-platform-installation` before starting the service (`spring.jpa.hibernate.ddl-auto=validate`, `spring.sql.init.mode=never`).
