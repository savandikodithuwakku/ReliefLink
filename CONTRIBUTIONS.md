# ReliefLink — Module and Networking Responsibilities

ReliefLink is a React/Spring Boot web application. The member split below follows the original five-member proposal: each module owns business behavior and its associated networking responsibilities. These are module responsibilities, not claims about individual authorship.

| Member/module | Java ownership | Integrated networking |
|---|---|---|
| 1 — Resident intake | `member1_resident/IntakeService.java`, request handlers and validation | `TcpRequestServer` and `SocketRequestGateway` carry incident and supply submissions with request IDs and acknowledgements; `InetAddress` resolves configured hosts. |
| 2 — Rescue and alerts | `member2_rescue/DispatchService.java` and `UdpAlertService.java` | Rescue team registration, assignment acceptance and progress use TCP; UDP carries best-effort urgent incident, assignment and shortage alerts to the backend event relay. |
| 3 — Coordinator | `member3_coordinator/CoordinationService.java`, `AuthService.java`, `SecureCoordinatorServer.java`, `TlsConfig.java` | Spring coordinator login and privileged actions are forwarded through an `SSLSocket`; the JSSE `SSLServerSocket` validates the role in the shared request processor. |
| 4 — Inventory | `member4_inventory/InventoryService.java`, `FulfillmentService.java` | `ExecutorService` processes competing reservations; `ReentrantLock` makes stock updates atomic and synchronization protects request/team state. |
| 5 — Live hub | `member5_livehub/EventHub.java`, `web/NioSseBridge.java` | `Selector`, `ServerSocketChannel`, `SocketChannel` and `ByteBuffer` distribute live state to authorized internal clients; the Spring bridge forwards NIO events to authenticated browser SSE. |

Integration, security, frontend, documentation and testing are shared project responsibilities. No desktop UI is part of the active architecture.

## Structure

| Folder | Responsibility |
|---|---|
| `backend/` | Spring Boot HTTPS API, authentication, one shared domain state, network services and tests |
| `frontend/` | React/Vite role dashboards and SSE client |
| `certs/` | Local demo HTTPS/JSSE certificate and truststore |
| `docs/` | Network architecture, ports and demonstrations |

The backend's `ReliefWebEngine` constructs the domain handlers once and injects their `RequestProcessor` into TCP and TLS listeners. `ReliefState` remains the only source of incidents, teams, supplies and stock. NIO snapshots read that same state; UDP alerts carry notifications only and never replace authoritative assignment or inventory records.

## Local checks

```powershell
mvn -f backend\pom.xml clean verify
npm --prefix frontend test
npm --prefix frontend run build
```

See [README.md](README.md) for startup instructions and demo accounts, and [docs/NETWORK-ARCHITECTURE.md](docs/NETWORK-ARCHITECTURE.md) for protocol flow and evidence.
