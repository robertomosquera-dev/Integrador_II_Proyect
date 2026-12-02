# Gateway integration report

**Estado: INCOMPLETO.** Gateway configuration and isolated tests pass, but the required process-level biometric journey is blocked: User Service's Uvicorn returns HTTP 400 (`Invalid HTTP request received`) for registration multipart when it is forwarded through the real Gateway. No full end-to-end result is claimed.

## Changes

- Gateway now routes `/api/user/**` and `/api/account/**`, strips only those prefixes, removes external identity/internal-token headers, validates User Service RS256 JWTs, denies `/internal/**`, and serves both service OpenAPI specs through one Swagger UI.
- Account and User Service OpenAPI metadata now use Gateway server prefixes; Account's internal provisioning endpoint is hidden from public docs.
- The existing `scripts/account-e2e.sh` / `AccountUserSystem` runner starts separate databases, both services and Gateway, and sends client calls through Gateway. It reads biometric inputs only from `ACCOUNT_E2E_FACE` and `ACCOUNT_E2E_LIVE_VIDEO` external paths.
- Gateway integration tests cover route rewriting, a 3 MiB multipart payload, JWT checks, internal-route blocking, and OpenAPI selection/servers.
- The authorized private photo/video were copied outside the repository and verified byte-for-byte before removal. Exact-path ignore rules were added. The `main` and `account` refs were history-filtered and updated on origin; the original biometric blobs are no longer reachable from those refs. This does not remove copies from clones, caches, or hidden provider refs.

## Verification

- `./account/mvnw clean verify` — **passed**, 90 Account tests.
- `JAVA_HOME=/home/robert/.sdkman/candidates/java/25.0.4-amzn PATH=/home/robert/.sdkman/candidates/java/25.0.4-amzn/bin:$PATH ./account/mvnw -f gateway/pom.xml clean verify -q` — **passed**, 5 Gateway tests.
- User Service registration/login regression subset — **90 passed, 2 skipped**. The skipped tests are `test_face_login_rejects_different_person_through_http` (needs `face_2.png`) and `test_face_login_matches_only_its_registered_account_through_http` (needs `face_2.png` and `face_4.jpeg`). The available authorized captures show one person; they were not reused as distinct identities.
- `./scripts/account-e2e.sh` with external biometric paths — **failed** at the initial `POST /api/user/auth/register/user`: Uvicorn returned 400 before registration. Consequently activation/login, PENDING recovery, transfer/idempotency, and authenticated queries were not verified through all three live processes.
- Gateway tests forward the multipart unchanged to an HTTP test upstream; that does not clear the real Uvicorn failure above.

## Repeat

```bash
export ACCOUNT_E2E_FACE=/path/outside/repository/face.jpg
export ACCOUNT_E2E_LIVE_VIDEO=/path/outside/repository/face-live.mp4
export JAVA_HOME=/path/to/jdk-25
export PATH="$JAVA_HOME/bin:$PATH"
./scripts/account-e2e.sh
```

The Gateway uses `GATEWAY_PORT`, `USER_SERVICE_URL`, `ACCOUNT_SERVICE_URL`, `GATEWAY_SECURITY_PUBLIC_KEY`, `GATEWAY_SECURITY_ISSUER`, and `GATEWAY_SECURITY_AUDIENCE`; configure the services' existing database/JWT/internal-token environment variables as usual. Do not put secrets or biometric files in the repository.

## Git

Commits created: `ef2168f` (Gateway routes/security/docs), `f8a0c38` (joint runner and biometric test fixtures), and `257b846` (exact-path ignore rules). The history-filtered refs and ignore rules are published on `origin/main` and `origin/account`, both at `257b846`; the two feature commits remain local. The known old blobs are absent from the Git object store and the sanitized branch refs. This does not establish removal from provider caches, hidden refs, or other clones.
