# Runtime Validation Report

**Generated:** 2026-12-02
**Target:** `D:\projects\network project`
**Application:** React/Vite frontend with Spring Boot HTTPS gateway and integrated Java networking services

## Summary

| Validation | Result | Exit code | Evidence |
|---|---:|---:|---|
| Backend clean verification | PASS | 0 | 10 tests, 0 failures/errors/skips |
| Frontend unit tests | PASS | 0 | 5 tests |
| Frontend production build | PASS | 0 | Vite build completed |
| Browser E2E | PASS | 0 | 3 Playwright tests |
| Isolated startup | PASS | n/a | Spring Boot ready on HTTPS 8444 in 4.77 seconds |
| Worktree diff check | PASS | 0 | `git diff --check` |

**Overall:** PASS for the tested coursework workflows. This is not a production security certification.

## Environment and startup

- Java 21.0.8, Maven 3.9.11, Node.js 22.16.0 and npm 10.9.2.
- Docker daemon responded to `docker info`; no container service is needed because the application uses in-memory state and has no external database or broker.
- Playwright ran headlessly with the cached Chromium executable through `RELIEFLINK_CHROME_PATH`. Its managed browser download was not completed; the cached browser was sufficient for the actual E2E run.
- Ports confirmed listening after final startup: HTTPS 8444, Vite 5174, TCP 6000, NIO 6001, UDP 6002, and TLS 6443. The previous application on 8443/5173 remained running and untouched.
- Effective socket settings were `RELIEFLINK_TCP_PORT=6000`, `RELIEFLINK_NIO_PORT=6001`, `RELIEFLINK_UDP_PORT=6002`, and `RELIEFLINK_TLS_PORT=6443`; Spring's port was set separately with `--server.port=8444`. Browser E2E ran against the frontend configured for this backend.
- Final Java process PID 18968 remained active after E2E. Startup log lines show each listener and the NIO-to-SSE bridge.
- A TLS client negotiated TLS 1.3. The served certificate SHA-256 fingerprint matched `certs/server-keystore.p12` exactly (`308C255F63C56291CE4035D9F1AF755A211D09B3E99DAEC07EB59488C9D6160D`); the internal TLS integration tests also validated trust and hostname behavior.
- Tomcat's startup message names `C:\Users\Savandi\.keystore`, although that file is absent and the served fingerprint matches the configured repository PKCS12 certificate. The log-path discrepancy remains unexplained; the active TLS handshake and certificate identity were verified.

### Previous isolated-startup report

The earlier 8444 process did start successfully: its log records all requested listeners and `Started ReliefLinkWebApplication in 11.771 seconds`; it remained active for about 2 hours. Its Maven wrapper later exited with code 1 after reporting child-process exit `-1`, when I intentionally stopped that isolated process to reload the updated build. This was not a port-binding, TLS, truststore, or Spring startup failure. The later clean rebuild initially hit the expected Windows JAR file lock while the service was active; stopping only that isolated Java PID released the file, after which `clean verify` passed.

That earlier run also logged `HttpMessageNotWritableException` after browsers closed SSE streams: the generic exception handler attempted to return JSON for an already-closed `text/event-stream`. `ApiExceptionHandler` now handles client-disconnect I/O for `/api/events` without writing a JSON body. A regression test passes, and the final E2E startup log contains no corresponding warning/error entries.

## Six-concept compliance matrix

| Concept and required Java types | Active source and methods | Business workflow | Executed evidence |
|---|---|---|---|
| **TCP:** `java.net.Socket`, `java.net.ServerSocket`, input/output streams | [`TcpRequestServer.java`](../backend/src/main/java/com/relieflink/member1_resident/TcpRequestServer.java) — constructor, `start`, `acceptLoop`, `serve`; [`SocketRequestGateway.java`](../backend/src/main/java/com/relieflink/web/SocketRequestGateway.java) — `exchange` | Browser operations are routed through TCP for incident and supply intake, rescue status/assignment operations, and stock fulfillment; framed requests receive matching ACK/ERROR replies. | `NetworkingProtocolIntegrationTest.realSocketWorkflowsShareStateAndFanOutThroughUdpNioAndTls`; startup log shows TCP bound to 6000; E2E logs correlate browser actions with TCP requests and acknowledgements. |
| **UDP:** `java.net.DatagramSocket`, `java.net.DatagramPacket` | [`UdpAlertService.java`](../backend/src/main/java/com/relieflink/member2_rescue/UdpAlertService.java) — `start`, `sendAlert`, `receiveLoop` | Critical incident, rescue assignment/resolution and low-stock alerts are sent as datagrams, validated/deduplicated by the receiver and forwarded to NIO/SSE. | `NetworkingProtocolIntegrationTest.realSocketWorkflowsShareStateAndFanOutThroughUdpNioAndTls` verifies send/receive and deduplication; `lostUdpAssignmentAlertDoesNotLoseTcpAssignmentState` simulates 100% alert loss and verifies authoritative assignment retrieval over TCP. E2E logs show urgent incident, assignment and shortage datagrams. |
| **IP addressing/DNS:** `java.net.InetAddress`, `java.net.InetSocketAddress` | `InetAddress.getByName` is used by [`TcpRequestServer.java`](../backend/src/main/java/com/relieflink/member1_resident/TcpRequestServer.java), [`SocketRequestGateway.java`](../backend/src/main/java/com/relieflink/web/SocketRequestGateway.java), [`UdpAlertService.java`](../backend/src/main/java/com/relieflink/member2_rescue/UdpAlertService.java), [`SecureCoordinatorServer.java`](../backend/src/main/java/com/relieflink/member3_coordinator/SecureCoordinatorServer.java), [`SecureCoordinatorGateway.java`](../backend/src/main/java/com/relieflink/web/SecureCoordinatorGateway.java), [`EventHub.java`](../backend/src/main/java/com/relieflink/member5_livehub/EventHub.java), and [`NioSseBridge.java`](../backend/src/main/java/com/relieflink/web/NioSseBridge.java). | Listener addresses and gateway destinations are independently configurable as hostnames or IP literals; configured endpoints are resolved before binding or connecting. | The protocol integration test resolves `localhost` to loopback and confirms an invalid `.invalid` hostname raises `UnknownHostException`; real socket tests connect through the configured host. |
| **SSL/TLS / JSSE:** `SSLContext`, `SSLSocket`, `SSLServerSocket` | [`TlsConfig.java`](../backend/src/main/java/com/relieflink/member3_coordinator/TlsConfig.java) — `serverContext`, `clientContext`; [`SecureCoordinatorServer.java`](../backend/src/main/java/com/relieflink/member3_coordinator/SecureCoordinatorServer.java) — `start`, `acceptLoop`, `serve`; [`SecureCoordinatorGateway.java`](../backend/src/main/java/com/relieflink/web/SecureCoordinatorGateway.java) — `exchange` | Coordinator login, triage/priority, team assignment, incident closure and supply approval use the internal JSSE TLS socket; privileged message types are rejected on plain TCP and role checks remain enforced. | Protocol integration test performs a real trusted TLS handshake, hostname validation, negotiated TLS version checks and resident-role denial. Runtime logs show TLS 1.3 coordinator operations; the served HTTPS certificate matches the configured P12 certificate. |
| **Multithreading and atomic reservations:** `ExecutorService`, `synchronized`, `ReentrantLock` | [`FulfillmentService.java`](../backend/src/main/java/com/relieflink/member4_inventory/FulfillmentService.java) — `reserve`, `reserveSupply`, `reserveConcurrently`; [`InventoryService.java`](../backend/src/main/java/com/relieflink/member4_inventory/InventoryService.java) — `reserve`; synchronized domain transitions are in [`DispatchService.java`](../backend/src/main/java/com/relieflink/member2_rescue/DispatchService.java) and [`ReliefState.java`](../backend/src/main/java/com/relieflink/shared/ReliefState.java). | Worker pools handle simultaneous TCP/TLS clients and fulfillment requests. The fair `ReentrantLock` protects the inventory check-and-subtract operation; synchronized transitions protect shared request/team state. | The protocol test reserves two 10-unit approved requests concurrently against 15 units: one succeeds, one fails, and stock remains 5 (never negative). The same test verifies backward incident-status transitions are rejected. |
| **Java NIO:** `Selector`, `ServerSocketChannel`, `SocketChannel`, `ByteBuffer` | [`EventHub.java`](../backend/src/main/java/com/relieflink/member5_livehub/EventHub.java) — constructor, `start`, `run`, `read`, `handleFrame`, `write`; [`NioSseBridge.java`](../backend/src/main/java/com/relieflink/web/NioSseBridge.java) — `start`, `run`, `readFrames`; browser fan-out uses [`SseEventBus.java`](../backend/src/main/java/com/relieflink/web/SseEventBus.java) and [`StateController.java`](../backend/src/main/java/com/relieflink/web/StateController.java). | One selector hub distributes authoritative shared-state events and UDP alerts to subscribers; Spring reconnects/re-subscribes and forwards role-filtered events to authenticated browser SSE. | Protocol tests use multiple real NIO channels, fragmented subscriptions/reads, fan-out, partial frame writes, disconnect/reconnect snapshots and unauthorized subscription rejection. Playwright confirms incident and supply statuses update without refresh. |

The shared services are wired by [`ReliefWebEngine.java`](../backend/src/main/java/com/relieflink/web/ReliefWebEngine.java) around one `ReliefState`; TCP, TLS, UDP, NIO, REST and SSE do not maintain duplicate business records.

## Test evidence and scope

### Backend

Command: `mvn -f backend\pom.xml clean verify`
Exit code: **0** — **10 passed, 0 failed, 0 errors, 0 skipped**.

Included tests:

- `NetworkingProtocolIntegrationTest.realSocketWorkflowsShareStateAndFanOutThroughUdpNioAndTls`
- `NetworkingProtocolIntegrationTest.lostUdpAssignmentAlertDoesNotLoseTcpAssignmentState`
- `NetworkingProtocolIntegrationTest.nioHubCompletesPartiallyWrittenLargeFrames`
- `ReliefWebEngineTest.webAdapterPreservesIncidentAssignmentAndSupplyWorkflows`
- `RoleDataAccessTest.snapshotsAndLiveEventsRespectRoleOwnership`
- `ApiExceptionHandlerTest.disconnectedSseClientDoesNotWriteJsonIntoEventStream`
- Four `WebAuthenticationTest` cases for four demo-role logins, credential failures, anonymous/cross-role denial, identity and logout.

### Frontend

- `npm --prefix frontend test`: exit code **0**, 5 passed. Includes event identity regressions for successive stock levels and distinct alerts.
- `npm --prefix frontend run build`: exit code **0**.

### Browser E2E

Command: `npm --prefix frontend run test:e2e`
Exit code: **0** — **3 passed, 0 failed**.

[`auth.spec.js`](../frontend/e2e/auth.spec.js) uses independent browser contexts for all four roles and checks authentication/role restrictions. [`incident-workflow.spec.js`](../frontend/e2e/incident-workflow.spec.js) covers resident report, coordinator review/priority/TLS assignment, rescue acceptance and availability, `EN_ROUTE` → `IN_PROGRESS` → `RESOLVED`, coordinator closure and resident live status. [`supply-workflow.spec.js`](../frontend/e2e/supply-workflow.spec.js) covers resident request, coordinator approval, relief-center reservation, low-stock alert, dispatch/delivery, resident live `DELIVERED` status and persistence. The supply test asserts a single coordinator-facing low-stock alert and restores the inventory afterward.

The tests also exercise unauthorized actions, invalid credential/login behavior, invalid rescue progress transitions, UDP packet loss, TLS handshakes, competing inventory reservations and NIO reconnect behavior. Final runtime output contains correlated TCP ACKs, UDP send/receive events, TLS 1.3 coordinator operations and NIO/SSE delivery.

## Proposal and repository review

- Member 1: resident portal, TCP and `InetAddress`.
- Member 2: rescue-team workflow and UDP.
- Member 3: coordinator privileges and SSL/TLS.
- Member 4: inventory, `ExecutorService`, synchronization and `ReentrantLock`.
- Member 5: Java NIO and real-time event distribution.
- [`CONTRIBUTIONS.md`](../CONTRIBUTIONS.md) matches this division; no additional edit was required for this verification.
- The active backend/frontend source sets are under `backend/` and `frontend/`; no legacy desktop entrypoint is referenced by the active app. The tracked shared Swing entrypoints `src/main/java/com/relieflink/AllInOneApp.java` and `Launcher.java` had no external references and were removed in this cleanup. No root `src/main/java` files remain; there is no root Maven POM or old test launcher.
- The obsolete tracked `src/test/java/com/relieflink/EndToEndTest.java` targeted the removed `ReliefServer` stack, imported source packages that no longer exist, and referenced missing `test.bat`/`test.sh` launchers. It was deleted after confirming that the current backend integration tests and Playwright E2E cover the active web implementation; it was not part of the active test commands.
- Demo account passwords and the demo keystore password are hardcoded coursework fixtures, documented as non-production. No production secret should be inferred from them. The repository also uses a self-signed local certificate and in-memory sessions/state.
- The existing web migration is committed on `main` at `a6e6406` (PR #1). This cleanup remains uncommitted; no additional commit, push or pull request was created.

## Limitations and readiness

- State and sessions are in memory and reset on backend restart; this is a coursework simulation, not persistent production storage.
- Demo credentials, self-signed certificate and process-local gateway key are not suitable for public deployment.
- The Tomcat keystore-path log discrepancy described above remains a logging/configuration question, despite the successful handshake and exact certificate fingerprint match.
- Playwright used a cached Chromium executable rather than the Playwright-managed browser download; all requested browser journeys ran successfully.

**PR status:** The prior web migration is on `main`; the cleanup changes are uncommitted and no new PR was created.
