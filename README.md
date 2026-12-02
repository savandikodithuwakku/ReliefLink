# ReliefLink

ReliefLink is a **web-based Java Network Programming coursework simulation** for coordinating disaster response and relief supplies. The React interface and its four role-based dashboards are preserved; Spring Boot is the HTTPS gateway into integrated Java TCP, UDP, JSSE/TLS and NIO services that all use one in-memory application state.

> **Training simulation only.** This project is not an emergency service and must not be used to coordinate real incidents.

## Project layout

```text
backend/       Spring Boot API, domain workflows and Java networking services
frontend/      React application built with Vite
certs/         Local demo HTTPS/JSSE certificate and truststore
docs/          Network architecture and coursework demonstrations
```

See [docs/NETWORK-ARCHITECTURE.md](docs/NETWORK-ARCHITECTURE.md) for the architecture diagram, protocol-to-workflow map, test evidence and port configuration.

## Requirements

- JDK 17 or newer
- Maven 3.6 or newer
- Node.js 20.19+ or 22.12+ and npm

## Run locally

On Windows, run `run-web.bat` from the repository root. It opens separate backend and frontend terminals. Install frontend dependencies once if needed:

```powershell
npm --prefix frontend install
```

Or start each process in its own terminal:

```powershell
cd backend
mvn spring-boot:run
```

```powershell
cd frontend
npm run dev
```

Open [http://localhost:5173](http://localhost:5173). Vite proxies `/api` requests to the HTTPS API at `https://localhost:8443`. A browser may show a certificate warning because the included certificate is self-signed and intended only for local coursework.

To run a second frontend against a separate backend instance without interrupting an existing local run, set `RELIEFLINK_API_TARGET` before starting Vite, for example:

```powershell
$env:RELIEFLINK_API_TARGET = 'https://localhost:8444'
npm --prefix frontend run dev -- --port 5174
```

## Demo accounts

Choose a demo role on the login screen or use:

| Role | Username | Password |
|---|---|---|
| Resident | `resident` | `resident123` |
| Rescue team | `rescue` | `team123` |
| Coordinator | `coordinator` | `relief123` |
| Relief center | `center` | `center123` |

Records, stock and sessions are held in memory and reset when the backend restarts.

## Role workflows

- **Resident:** report incidents, request supplies, and track personal incident and supply records.
- **Rescue team:** manage availability, retrieve/accept/decline assignments, and report response progress.
- **Coordinator:** review and prioritize incidents, assign teams, close resolved cases, and approve/reject supply requests.
- **Relief center:** view eligible requests, reserve stock, restock inventory, and confirm dispatch/delivery.
- **Shared monitoring:** role-authorized event updates arrive over the Java NIO hub, pass through the backend SSE bridge, and update the browser without polling for each change.

All roles use the same domain state and inventory service. `/api/state` and SSE events are filtered by the authenticated role; resident records are limited to that resident, team views to their assigned team, and relief centers see only requests that have been approved.

## Java networking services

Spring Boot is the browser-facing gateway; the relevant business actions make actual socket connections inside the backend:

| Protocol | Default port | Integrated workflow |
|---|---:|---|
| HTTPS API | 8443 | Authenticated React-to-Spring requests and SSE subscriptions |
| TCP request/reply | 5000 | Incident/supply submissions, rescue assignment/progress actions, and inventory fulfillment with framed acknowledgements |
| Java NIO event hub | 5001/TCP | Selector-based multi-client event distribution and state snapshots |
| UDP alerts | 5002/UDP | Urgent incident, assignment, resolved-case and stock-shortage datagrams, then NIO/SSE forwarding |
| Coordinator JSSE/TLS | 5443/TCP | Coordinator login, triage, assignment, closure and supply approval over validated `SSLSocket` connections |
| Vite frontend | 5173 | Local React development server |

Socket bind and gateway hostnames/IPs and ports are configurable with `RELIEFLINK_TCP_HOST`, `RELIEFLINK_TCP_GATEWAY_HOST`, `RELIEFLINK_TCP_PORT`, `RELIEFLINK_UDP_HOST`, `RELIEFLINK_UDP_TARGET_HOST`, `RELIEFLINK_UDP_PORT`, `RELIEFLINK_UDP_DROP_RATE`, `RELIEFLINK_TLS_HOST`, `RELIEFLINK_TLS_GATEWAY_HOST`, `RELIEFLINK_TLS_PORT`, `RELIEFLINK_NIO_HOST`, `RELIEFLINK_NIO_GATEWAY_HOST`, and `RELIEFLINK_NIO_PORT`. The default socket listeners use loopback. Keep them on trusted interfaces; browser clients should use the HTTPS API rather than connect directly to internal protocol ports.

Coordinator JSSE clients validate the configured PKCS12 truststore and hostname. The backend requires the repository's demo certificate files. For LAN browser access, deploy a certificate whose SAN includes the chosen host/IP and configure the browser-facing HTTPS endpoint accordingly; do not disable certificate validation.

UDP notifications are deliberately best-effort and are not authoritative. Assignment state and acceptance remain retrievable over TCP if a datagram is lost. Set `RELIEFLINK_UDP_DROP_RATE=1` only to demonstrate packet loss; normal operation uses `0`.

The supplied coursework proposal lists URL/URI as optional for external reference resources, not as a required ReliefLink workflow, so no unrelated URL/URI feature was added.

## Verification

Run backend unit and real-protocol integration tests, frontend unit tests and the production build:

```powershell
mvn -f backend\pom.xml clean verify
npm --prefix frontend test
npm --prefix frontend run build
```

`NetworkingProtocolIntegrationTest` opens real sockets and checks TCP framing/acknowledgements, UDP receipt/deduplication/loss recovery, DNS/IP resolution, TLS certificate validation and authorization, simultaneous inventory reservations, and NIO client fan-out/reconnect. See the architecture guide for the test-to-requirement map.

Run the browser E2E suite with the isolated web app running on ports 8444/5174:

```powershell
npm --prefix frontend run test:e2e
```

Install the Playwright Chromium browser once if it is not already available:

```powershell
cd frontend
npx playwright install chromium
cd ..
```

The suite defaults to `http://localhost:5174`; set `RELIEFLINK_BASE_URL` to test another frontend URL. `RELIEFLINK_CHROME_PATH` can point Playwright to an already-installed Chromium executable when its managed browser is unavailable.

The browser suite uses separate contexts for role authorization and exercises incident-to-rescue closure and supply approval-to-delivery, including live SSE updates and persistence checks.

## Security note

The demo credentials, self-signed certificate, in-memory session store and ephemeral shared protocol key are coursework-only. Do not expose this setup to the public internet or reuse its credentials in production.
