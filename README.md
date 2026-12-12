<div align="center">

# komoxyz-omlox-hub

**omlox Hub 兼容的定位中间件** · An omlox Hub-compatible location middleware

[🌐 官网 Official Website](https://www.komoxyz.com) · [License: MIT](LICENSE)

[English](#english) | [中文](#中文)

</div>

---

<a name="english"></a>
## English

**komoxyz-omlox-hub** is a modular, cloud-native location middleware that implements an [omlox Hub](https://www.omlox.com)-compatible API. It ingests real-time positioning data from providers (UWB, BLE, etc.), normalizes it, runs geofence and collision detection, streams live updates over WebSocket/MQTT, and persists historical trajectories for querying.

> 🏠 **Official website:** [https://www.komoxyz.com](https://www.komoxyz.com)

### Features

- **omlox-compatible REST API** — providers, trackables, zones, fences, anchors, locations, and more.
- **Multi-protocol ingestion** — HTTP (PUT) and MQTT (`omlox/json/location_updates/...`) position intake.
- **Coordinate transforms** — CRS mapping and `local`-frame calibration via zone anchors.
- **Geofence state machine** — ordered ENTER/EXIT events, occupancy queries, collision detection.
- **Real-time streaming** — WebSocket subscriptions and outbound MQTT publish.
- **Historical storage** — batched, month-partitioned trajectory persistence with time-window queries.
- **Operations APIs** — stats, license, health aggregation, version, adapters (Cisco etc.), validators.

### Architecture

The system is a set of Spring Boot microservices orchestrated around RocketMQ, with MongoDB / PostgreSQL / Redis for state and Nacos for service discovery.

| Module | Role |
| --- | --- |
| `komoxyz-common` | Shared library: models, transforms, CRS, rule engine |
| `komoxyz-gateway` | API gateway (WebFlux): routing, JWT, rate limiting, CORS |
| `komoxyz-entity` | Entity CRUD (the sole MongoDB writer) |
| `komoxyz-ingest` | Position ingestion + normalization + rule-based selection |
| `komoxyz-geofence` | Geofence state machine + collision detection |
| `komoxyz-stream` | WebSocket subscriptions / MQTT outbound |
| `komoxyz-history` | RocketMQ → PostgreSQL batched persistence + queries |
| `komoxyz-ops` | stats / license / health / version / validators / adapters |

### Tech Stack

- Java 21
- Spring Boot 3.3.x · Spring Cloud 2023.0.x · Spring Cloud Alibaba (Nacos)
- MongoDB · PostgreSQL · Redis
- Apache RocketMQ
- Eclipse Paho (MQTT)
- MyBatis-Plus

### Prerequisites

- JDK 21
- Maven 3.9+
- MongoDB 7.x, PostgreSQL 16.x, Redis 7.x
- RocketMQ 5.x, Nacos 2.x
- EMQX (optional, for MQTT ingestion)

### Build

```bash
mvn -B clean package
```

Each deployable module produces a Spring Boot fat jar under `target/`.

### Run

Every service reads its configuration from environment variables (with sane defaults for local development). See each module's `src/main/resources/application.yml` for the full list. Core settings include:

| Variable | Description | Default |
| --- | --- | --- |
| `SERVER_PORT` | HTTP port | per module |
| `MONGODB_URI` | MongoDB connection string | `mongodb://hub:changeme@localhost:27017/komoxyz_hub?authSource=admin` |
| `POSTGRES_URL` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | PostgreSQL connection | local |
| `REDIS_HOST` / `REDIS_PORT` | Redis | `localhost:6379` |
| `ROCKETMQ_NAMESRV_ADDR` | RocketMQ name server | `localhost:9876` |
| `NACOS_SERVER_ADDR` | Nacos server | `localhost:8848` |
| `MQTT_BROKER_URL` | EMQX broker | `tcp://localhost:1883` |

> ⚠️ Replace `changeme` passwords with your own before any deployment.

### Docker

A multi-stage `Dockerfile` builds any module into a layered image:

```bash
docker build -f Dockerfile --build-arg SERVICE=komoxyz-entity -t komoxyz-entity .
```

### License

Released under the [MIT License](LICENSE). © 2026 [komoxyz](https://www.komoxyz.com).

---

<a name="中文"></a>
## 中文

**komoxyz-omlox-hub** 是一个模块化、云原生的定位中间件，实现了 [omlox Hub](https://www.omlox.com) 兼容的 API。它接入来自 provider（UWB、BLE 等）的实时定位数据，进行归一化，执行围栏与碰撞检测，通过 WebSocket/MQTT 推送实时更新，并持久化历史轨迹以供查询。

> 🏠 **官网：** [https://www.komoxyz.com](https://www.komoxyz.com)

### 特性

- **omlox 兼容 REST API** —— provider、trackable、zone、fence、anchor、location 等资源。
- **多协议接入** —— HTTP（PUT）与 MQTT（`omlox/json/location_updates/...`）位置上报。
- **坐标变换** —— CRS 映射，以及通过 zone anchor 标定的 `local` 坐标系。
- **围栏状态机** —— 严格有序的 ENTER/EXIT 事件、占用反查、碰撞检测。
- **实时推送** —— WebSocket 订阅与 MQTT 出站发布。
- **历史存储** —— 按月分区、批量落库的轨迹持久化与时间窗口查询。
- **运维 API** —— stats、license、health 聚合、version、adapter（Cisco 等）、validator。

### 架构

系统是一组围绕 RocketMQ 编排的 Spring Boot 微服务，用 MongoDB / PostgreSQL / Redis 存状态，用 Nacos 做服务发现。

| 模块 | 职责 |
| --- | --- |
| `komoxyz-common` | 共享库：模型、变换、CRS、规则引擎 |
| `komoxyz-gateway` | API 网关（WebFlux）：路由、JWT、限流、CORS |
| `komoxyz-entity` | 实体 CRUD（唯一写 MongoDB 的模块） |
| `komoxyz-ingest` | 位置接入 + 归一化 + 规则择优 |
| `komoxyz-geofence` | 围栏状态机 + 碰撞检测 |
| `komoxyz-stream` | WebSocket 订阅 / MQTT 出站 |
| `komoxyz-history` | RocketMQ → PostgreSQL 批量落库 + 历史查询 |
| `komoxyz-ops` | stats / license / health / version / validator / adapter |

### 技术栈

- Java 21
- Spring Boot 3.3.x · Spring Cloud 2023.0.x · Spring Cloud Alibaba（Nacos）
- MongoDB · PostgreSQL · Redis
- Apache RocketMQ
- Eclipse Paho（MQTT）
- MyBatis-Plus

### 环境要求

- JDK 21
- Maven 3.9+
- MongoDB 7.x、PostgreSQL 16.x、Redis 7.x
- RocketMQ 5.x、Nacos 2.x
- EMQX（可选，用于 MQTT 接入）

### 构建

```bash
mvn -B clean package
```

每个可部署模块会在 `target/` 下产出 Spring Boot 可执行 jar。

### 运行

每个服务通过环境变量读取配置（本地开发带合理默认值），完整配置项见各模块 `src/main/resources/application.yml`。核心配置如下：

| 环境变量 | 说明 | 默认值 |
| --- | --- | --- |
| `SERVER_PORT` | HTTP 端口 | 各模块不同 |
| `MONGODB_URI` | MongoDB 连接串 | `mongodb://hub:changeme@localhost:27017/komoxyz_hub?authSource=admin` |
| `POSTGRES_URL` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | PostgreSQL 连接 | 本地 |
| `REDIS_HOST` / `REDIS_PORT` | Redis | `localhost:6379` |
| `ROCKETMQ_NAMESRV_ADDR` | RocketMQ NameServer | `localhost:9876` |
| `NACOS_SERVER_ADDR` | Nacos 地址 | `localhost:8848` |
| `MQTT_BROKER_URL` | EMQX broker | `tcp://localhost:1883` |

> ⚠️ 部署前请将 `changeme` 占位密码替换为你自己的密码。

### Docker

多阶段 `Dockerfile` 可将任意模块构建为分层镜像：

```bash
docker build -f Dockerfile --build-arg SERVICE=komoxyz-entity -t komoxyz-entity .
```

### 开源协议

本项目基于 [MIT License](LICENSE) 发布。© 2026 [komoxyz](https://www.komoxyz.com)。
