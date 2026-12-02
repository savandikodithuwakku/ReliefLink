# ReliefLink Network Architecture

ReliefLink remains a web application: React is the browser UI, Spring Boot is the HTTPS gateway, and integrated Java socket services route authenticated business operations to one shared domain processor and state.

## Topology

```mermaid
flowchart LR
    Browser[React role dashboards]
    API[Spring Boot HTTPS API<br/>authentication and role checks]
    TCP[TCP request gateway<br/>Socket / ServerSocket]
    TLS[Coordinator service<br/>SSLSocket / SSLServerSocket / JSSE]
    UDP[UDP alert relay<br/>DatagramSocket / DatagramPacket]
    NIO[Live event hub<br/>Selector / ServerSocketChannel<br/>SocketChannel / ByteBuffer]
    Bridge[NIO-to-SSE bridge]
    SSE[Authenticated, role-filtered SSE]
    Domain[RequestProcessor and domain handlers]
    State[(One ReliefState<br/>incidents, teams, requests)]
    Stock[InventoryService<br/>ReentrantLock]
    Workers[ExecutorService pools]

    Browser -->|HTTPS REST| API
    API -->|incident, supply, rescue and fulfillment actions| TCP
    API -->|coordinator login and privileged actions| TLS
    TCP --> Domain
    TLS --> Domain
    Domain --> State
    Workers --> Domain
    Domain -->|critical incident, assignment, shortage alert| UDP
    UDP -->|validated datagram| NIO
    Domain -->|entity changes| NIO
    NIO -->|authorized framed events and snapshots| Bridge
    Bridge --> SSE
    SSE -->|authenticated role-filtered stream| Browser
    Domain --> Stock
    Stock -->|atomic stock state and alerts| NIO
```

TCP and TLS listeners are part of the same backend process and dispatch to the same `RequestProcessor`; they do not have their own domain records or inventory. UDP is a notification path only. NIO distributes state changes to multiple internal subscribers, and the bridge carries received events to browsers through SSE. Browser SSE connections are validated against the current session and receive role-filtered data.

## Requirement compliance and executed tests

The integration test class uses real bound sockets (ephemeral ports for test isolation), not mocked transports. Current test evidence:

| Requirement | Implementation classes and paths | Active application workflow | Executed evidence |
|---|---|---|---|
| TCP request/reply | [TcpRequestServer.java](../backend/src/main/java/com/relieflink/member1_resident/TcpRequestServer.java), [SocketRequestGateway.java](../backend/src/main/java/com/relieflink/web/SocketRequestGateway.java), [ResidentController.java](../backend/src/main/java/com/relieflink/web/ResidentController.java), [RescueController.java](../backend/src/main/java/com/relieflink/web/RescueController.java), [InventoryController.java](../backend/src/main/java/com/relieflink/web/InventoryController.java) | Incident/supply submission; rescue registration, assignment retrieval/acceptance/progress; supply reservation and dispatch. Frames are newline-delimited, bounded and carry request IDs; the API waits for a matching ACK/ERROR. | `NetworkingProtocolIntegrationTest.realSocketWorkflowsShareStateAndFanOutThroughUdpNioAndTls` passes with parallel TCP incident submissions, unique request IDs, ACK checks, malformed-frame and internal-gateway rejection, and the TCP rescue lifecycle. |
| UDP notifications | [UdpAlertService.java](../backend/src/main/java/com/relieflink/member2_rescue/UdpAlertService.java), [IntakeService.java](../backend/src/main/java/com/relieflink/member1_resident/IntakeService.java), [CoordinationService.java](../backend/src/main/java/com/relieflink/member3_coordinator/CoordinationService.java), [InventoryService.java](../backend/src/main/java/com/relieflink/member4_inventory/InventoryService.java) | Critical incident, rescue assignment, resolution and low-stock notifications use actual `DatagramPacket`s. The receiver validates a process-random gateway key, deduplicates alert IDs and forwards the alert to NIO. | The protocol tests send and receive alerts, verify duplicate suppression and low-stock forwarding, and pass `lostUdpAssignmentAlertDoesNotLoseTcpAssignmentState`: with 100% simulated packet loss, the offer remains retrievable over TCP. |
| IP/DNS addressing | `java.net.InetAddress` in [TcpRequestServer.java](../backend/src/main/java/com/relieflink/member1_resident/TcpRequestServer.java), [SocketRequestGateway.java](../backend/src/main/java/com/relieflink/web/SocketRequestGateway.java), [UdpAlertService.java](../backend/src/main/java/com/relieflink/member2_rescue/UdpAlertService.java), [SecureCoordinatorServer.java](../backend/src/main/java/com/relieflink/member3_coordinator/SecureCoordinatorServer.java), [SecureCoordinatorGateway.java](../backend/src/main/java/com/relieflink/web/SecureCoordinatorGateway.java), [EventHub.java](../backend/src/main/java/com/relieflink/member5_livehub/EventHub.java), and [NetworkingProperties.java](../backend/src/main/java/com/relieflink/web/NetworkingProperties.java) | Listener bind addresses and gateway destinations are independently configurable as hostnames or IP literals. The test config binds to `127.0.0.1` and connects via `localhost`. | Protocol tests verify `localhost` resolves to loopback and an invalid `.invalid` hostname throws `UnknownHostException`; socket clients resolve the configured host before connecting. |
| Multithreading and atomic inventory | [FulfillmentService.java](../backend/src/main/java/com/relieflink/member4_inventory/FulfillmentService.java), [InventoryService.java](../backend/src/main/java/com/relieflink/member4_inventory/InventoryService.java), [ReliefState.java](../backend/src/main/java/com/relieflink/shared/ReliefState.java), [ReliefWebEngine.java](../backend/src/main/java/com/relieflink/web/ReliefWebEngine.java) | TCP/TLS accepted clients run through a bounded worker pool; supply fulfillment uses `ExecutorService`; synchronized state transitions prevent conflicting team assignments; `ReentrantLock` guards stock check-and-subtract. | The protocol test approves two 10-pack water requests against seeded stock of 15, reserves concurrently through independent TCP requests, and passes with exactly one success, remaining stock 5 and nonnegative inventory. |
| SSL/TLS with JSSE | [TlsConfig.java](../backend/src/main/java/com/relieflink/member3_coordinator/TlsConfig.java), [SecureCoordinatorServer.java](../backend/src/main/java/com/relieflink/member3_coordinator/SecureCoordinatorServer.java), [SecureCoordinatorGateway.java](../backend/src/main/java/com/relieflink/web/SecureCoordinatorGateway.java), [UserSessions.java](../backend/src/main/java/com/relieflink/web/UserSessions.java), [CoordinatorController.java](../backend/src/main/java/com/relieflink/web/CoordinatorController.java) | Coordinator login, snapshot, priority changes, team assignment, closure and supply approval use the internal TLS socket. The client loads the configured PKCS12 truststore and verifies the endpoint hostname; handler authorization checks the coordinator role. Browser-to-Spring HTTPS remains enabled separately. | Protocol tests pass an actual `SSLSocket` handshake, trusted-certificate and hostname validation, negotiated TLS 1.2/1.3 checks, and rejection of a resident-role privileged request. |
| Java NIO event distribution | [EventHub.java](../backend/src/main/java/com/relieflink/member5_livehub/EventHub.java), [NioSseBridge.java](../backend/src/main/java/com/relieflink/web/NioSseBridge.java), [StateController.java](../backend/src/main/java/com/relieflink/web/StateController.java), [SseEventBus.java](../backend/src/main/java/com/relieflink/web/SseEventBus.java) | Authorized `SocketChannel` subscribers receive a state snapshot then live incident/team/supply/stock/UDP-alert events. The bridge reconnects and re-subscribes; the browser consumes session-checked, role-filtered SSE. | Protocol tests pass with two real NIO channels, fragmented subscriptions and reads, fan-out and UDP-to-NIO forwarding, one-client disconnect while another remains live, reconnect snapshot, and rejection of an unauthenticated subscription. |

The active runtime uses the required `java.net` types: `Socket` and `ServerSocket` for TCP, `DatagramSocket` and `DatagramPacket` for UDP, and `InetAddress`/`InetSocketAddress` for resolving and binding configured endpoints. No separate URL/URI networking feature was added: the coursework proposal labels Java URL/URI use as optional for external reference resources and does not require it in a ReliefLink workflow.

## Authorization and state ownership

- `UserSessions` validates the HTTPS bearer token and role before a controller calls a protocol gateway.
- TCP/TLS service envelopes include an ephemeral process-only gateway key; privileged coordinator message types are not accepted on plain TCP.
- The NIO event hub and UDP receiver validate the same in-memory key. The key is removed from UDP messages before they enter the NIO/SSE path.
- `/api/state` snapshots and each SSE event are filtered by role: residents see their own records; rescue teams see their assigned incidents and team; relief centers see approved/fulfillable supply requests; coordinators can see the full operations view.
- The in-memory key and demo trust material are not production credential management.

## Ports and configuration

| Listener | Default | Configuration |
|---|---:|---|
| Spring HTTPS API | 8443 | Spring `server.port`; certificate in `backend/src/main/resources/application.properties` |
| TCP requests | 5000 | `RELIEFLINK_TCP_HOST`, `RELIEFLINK_TCP_PORT`; gateway destination via `RELIEFLINK_TCP_GATEWAY_HOST` |
| NIO hub | 5001/TCP | `RELIEFLINK_NIO_HOST`, `RELIEFLINK_NIO_PORT`; bridge destination via `RELIEFLINK_NIO_GATEWAY_HOST` |
| UDP alerts | 5002/UDP | `RELIEFLINK_UDP_HOST`, `RELIEFLINK_UDP_PORT`, `RELIEFLINK_UDP_TARGET_HOST`; test-only packet-loss rate via `RELIEFLINK_UDP_DROP_RATE` |
| Coordinator TLS | 5443/TCP | `RELIEFLINK_TLS_HOST`, `RELIEFLINK_TLS_PORT`; gateway destination via `RELIEFLINK_TLS_GATEWAY_HOST` |
| Vite frontend | 5173 | `frontend/vite.config.js`; optional API target via `RELIEFLINK_API_TARGET` |

Hostnames are resolved with `InetAddress.getByName`; an invalid configured bind or gateway host fails initialization/request explicitly. The internal listeners default to loopback. Keep them on trusted interfaces and expose the authenticated Spring HTTPS endpoint—not raw internal socket ports—to browser clients. The bundled certificate covers `localhost` and `127.0.0.1`; replace it with an appropriately trusted certificate containing the chosen SAN before LAN browser use.

## Run and test

Windows launch: `run-web.bat`. Manual startup and test commands are documented in [README.md](../README.md).

```powershell
mvn -f backend\pom.xml clean verify
npm --prefix frontend test
npm --prefix frontend run build
```

The automated socket test is [NetworkingProtocolIntegrationTest.java](../backend/src/test/java/com/relieflink/web/NetworkingProtocolIntegrationTest.java). Authorization filtering is covered by [RoleDataAccessTest.java](../backend/src/test/java/com/relieflink/web/RoleDataAccessTest.java). Browser journeys are in `frontend/e2e/`; the E2E command and browser setup are documented in [README.md](../README.md).

Latest verified results:

- `mvn -f backend\pom.xml clean verify`: 10 tests passed, including three real-protocol integration tests.
- `npm --prefix frontend test`: 5 tests passed.
- `npm --prefix frontend run build`: succeeded.
- `npm --prefix frontend run test:e2e`: 3 Playwright tests passed. They cover separate role contexts and authorization, incident reporting through rescue closure, and supplies through delivery with live updates and persisted state.

The isolated app was launched without stopping the existing application: Spring HTTPS 8444, Vite 5174, TCP 6000, NIO 6001, UDP 6002, and coordinator TLS 6443. Browser checks verified live event updates, including exactly one coordinator-facing low-stock alert. Disconnecting an SSE client is now handled without trying to serialize a JSON error into the closed event stream. The exact source-to-workflow mapping, startup evidence and test scope are in [runtime-validation-report.md](runtime-validation-report.md).
