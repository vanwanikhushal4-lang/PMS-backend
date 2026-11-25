# SCM backend

SCM runs on Spring Boot 2.7.18 and packages the Spring MVC, Hibernate and JSP application as an executable WAR. Java sources target Java 11.

## Project layout

- `src/main/java`: controllers, services, data access, models, and integration code.
- `src/main/resources`: configuration template.
- `src/main/webapp`: JSP views, servlet configuration, and static resources.
- `java/in/co/velox/fileSending`: additional legacy file-transfer sources retained from the supplied project; this directory is outside Maven's default source tree.
- `pom.xml`: the supplied Maven WAR build descriptor.

## Configuration and build

Use JDK 11 or 17 and Maven 3.9.9. Provide the existing SCM MySQL schema and configure storage before starting the application. For staging, keep credentials in the environment or external Spring configuration. Configure `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. The example properties file lists legacy settings. Stage schema changes explicitly with `SPRING_JPA_HIBERNATE_DDL_AUTO=none`.

```sh
mvn clean verify
java -jar target/SCM.war
```

The executable WAR uses embedded Tomcat and serves the JSPs at the root context by default. Set `SERVER_SERVLET_CONTEXT_PATH=/SCM` when the staging ingress expects that prefix. Use the same context in the mobile API URL. For the versioned mobile API, see the [staging setup and acceptance checks](ops/mobile/README.md).

Embedded credentials have been replaced with environment-variable reads in the published source:

| Variable | Purpose |
| --- | --- |
| `SCM_SMTP_USER` | Sender account for the legacy mail integration and examples |
| `SCM_SMTP_PASSWORD` | SMTP account credential |
| `SCM_SMTP_TEST_RECIPIENT` | Mail example recipient |
| `SCM_SMTP_TEST_CC` | Mail example additional recipients |
| `SCM_SMS_USER` | SMS example account |
| `SCM_SMS_PASSWORD` | SMS example credential |
| `SCM_SMS_RECIPIENT` | SMS example destination |
| `SCM_SMS_SENDER` | SMS example sender |
| `SCM_SMS_TOTP_SECRET` | Base32 secret used by the existing SMS OTP flow |
| `SCM_FILE_TRANSFER_USER` | Login account for the additional file-transfer sources |
| `SCM_FILE_TRANSFER_PASSWORD` | File-transfer login credential |

Supply the relevant values through the servlet container's environment. There are no built-in secret defaults. Keep deployment credentials in the ignored local configuration or your deployment's secret storage.
