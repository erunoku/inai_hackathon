# Requirements & Environment Setup — INAI Hackathon Platform

Этот документ содержит точный перечень зависимостей, версий и инструкций для запуска и переноса проекта на любой другой компьютер без поиска версий и ручной настройки БД.

---

## 1. Системные требования (что нужно установить на ПК)

| Компонент | Требуемая версия | Примечание |
|-----------|------------------|------------|
| **Java (JDK)** | **17 LTS** (проверено на `17.0.12`) | Обязательно JDK 17 (указано в `pom.xml`: `<java.version>17</java.version>`). Подойдёт Oracle JDK 17, Eclipse Temurin 17 или Amazon Corretto 17. |
| **Maven** | **Не требуется устанавливать отдельно** | В проект включён Maven Wrapper (`mvnw.cmd` / `mvnw`, wrapper `3.3.4`), который автоматически использует **Apache Maven 3.9.11**. |
| **Git** | Любая актуальная версия (2.x) | Для клонирования и работы с репозиторием. |
| **БД (СУБД)** | **Не требуется устанавливать отдельно** | Используется встроенная файловая БД **H2** (файл создаётся автоматически в `./data/hackathon.mv.db`). |
| **ОС** | Windows / Linux / macOS | На Windows используйте `.\mvnw.cmd`, на Linux/macOS — `./mvnw`. |

### Где скачать JDK 17
- Eclipse Temurin 17 (Adoptium): https://adoptium.net/temurin/releases/?version=17
- После установки проверьте в терминале:
  ```powershell
  java -version
  ```
  Ожидаемый вывод: версия `17.x.x`.

---

## 2. Версии фреймворков и библиотек (`pom.xml`)

Проект управляется `spring-boot-starter-parent` версии **3.3.5** (все версии стартеров синхронизированы этим parent POM):

| Группа / Артефакт | Назначение | Область (scope) |
|-------------------|------------|-----------------|
| `org.springframework.boot:spring-boot-starter-parent:3.3.5` | Родительский POM и управление версиями | parent |
| `org.springframework.boot:spring-boot-starter-web` | Spring MVC + встроенный Tomcat | compile |
| `org.springframework.boot:spring-boot-starter-thymeleaf` | Шаблонизатор Thymeleaf | compile |
| `org.springframework.boot:spring-boot-starter-data-jpa` | Spring Data JPA / Hibernate ORM | compile |
| `org.springframework.boot:spring-boot-starter-security` | Аутентификация, авторизация, BCrypt | compile |
| `org.springframework.boot:spring-boot-starter-validation` | Bean Validation (`@Valid`, аннотации DTO) | compile |
| `org.thymeleaf.extras:thymeleaf-extras-springsecurity6` | Интеграция Thymeleaf + Spring Security 6 | compile |
| `com.h2database:h2` | Встроенная база данных H2 | runtime |
| `org.springframework.boot:spring-boot-starter-test` | JUnit 5, Mockito, MockMvc | test |
| `org.springframework.security:spring-security-test` | `@WithUserDetails` и security-тесты | test |

> Все Maven-зависимости скачиваются автоматически при первом запуске `mvnw` (требуется доступ в интернет при первой сборке, далее кэшируются в `~/.m2/repository`).

---

## 3. Конфигурация приложения и БД

Основные настройки находятся в `src/main/resources/application.properties`:
- **Порт**: `8080`
- **Кодировка**: `UTF-8`
- **База данных (dev/прототип)**: H2 файловая
  - URL: `jdbc:h2:file:./data/hackathon;AUTO_SERVER=TRUE`
  - Пользователь: `sa`
  - Пароль: *(пусто)*
  - H2 Console: `http://localhost:8080/h2-console`
- **База данных для автотестов** (`src/test/resources/application.properties`): изолированная in-memory H2, чтобы тесты не затрагивали рабочую папку `./data/`.
- **Загрузка файлов (multipart)**: `max-file-size=2MB`, `max-request-size=5MB`.

---

## 4. Как перенести и запустить проект на новом ПК

1. **Клонировать репозиторий**:
   ```bash
   git clone https://github.com/sagakri/inai_hackathon.git
   cd inai_hackathon
   ```
2. **Проверить, что активна Java 17**:
   ```bash
   java -version
   ```
3. **Запустить тесты** (первый запуск также скачает все зависимости из Maven Central):
   ```powershell
   .\mvnw.cmd test
   ```
   *(На Linux/macOS: `./mvnw test`)*
4. **Запустить приложение**:
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```
   > Если проект лежит в папке с кириллицей в пути (например, `OneDrive\Документы\...`), на Windows `spring-boot:run` может не найти главный класс. В этом случае используйте сборку и запуск JAR:
   > ```powershell
   > .\mvnw.cmd clean package -DskipTests
   > java -jar target\hackathon-platform-1.0.0.jar
   > ```
5. **Открыть в браузере**:
   - Приложение: http://localhost:8080
   - H2 Console: http://localhost:8080/h2-console

6. **Сборка исполняемого JAR** (при необходимости):
   ```powershell
   .\mvnw.cmd clean package
   java -jar target/hackathon-platform-1.0.0.jar
   ```
