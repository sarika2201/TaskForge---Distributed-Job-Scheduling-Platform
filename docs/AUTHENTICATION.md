# Authentication and Authorization

## Roles

TaskForge has two application roles: `ADMIN` and `USER`. Public registration always creates a `USER`; the request DTO has no role field. `ADMIN` is granted through trusted provisioning and can access `/api/v1/admin/**`. Authenticated routes require a valid bearer access token. Role checks use the account's current database role, so a role change takes effect on the next request.

## Tokens and session storage

- Access tokens are HS256 JWTs. They contain the issuer, user ID (`sub`), session ID (`sid`), role, issued-at time, and expiration. The default lifetime is 15 minutes and can be set from 60 to 3600 seconds.
- Refresh tokens are opaque 256-bit random values. PostgreSQL stores only their SHA-256 digest in `auth_sessions`.
- Refresh rotates the digest under a row lock. The old refresh token cannot be used again, and rotation preserves the original session expiration (30 days by default, configurable from 1 to 90 days).
- Every bearer request validates the JWT and confirms that its session is active and its account is enabled. Logout revokes the session, which invalidates both the refresh token and outstanding access tokens immediately.
- Tokens are returned in JSON; the API does not use cookies. Send access tokens using `Authorization: Bearer <accessToken>`. Use HTTPS outside local development and do not log tokens or passwords.

## API flow

1. `POST /api/v1/auth/register` accepts `username`, `email`, and `password`. Passwords must be 12–72 characters and no more than 72 UTF-8 bytes. The service stores a BCrypt hash and returns the `USER` profile with an access/refresh token pair.
2. `POST /api/v1/auth/login` accepts `identifier` (username or email) and `password`. Unknown, disabled, or incorrect accounts receive the same `401 INVALID_CREDENTIALS` response.
3. Include the access token as a bearer token for protected endpoints. `GET /api/v1/auth/me` returns the current profile without a password hash.
4. `POST /api/v1/auth/refresh` accepts `refreshToken`, revokes that token through rotation, and returns a replacement pair. Reuse of the old token returns `401 INVALID_REFRESH_TOKEN`.
5. `POST /api/v1/auth/logout` requires the current access token and returns `204`. Its session is revoked immediately.

Validation failures return `400 VALIDATION_FAILED`, duplicate accounts return `409 ACCOUNT_CONFLICT`, missing/invalid access tokens return `401 UNAUTHORIZED`, and insufficient role access returns `403 FORBIDDEN`. Error bodies do not include stack traces or submitted values.

## Configuration

Set `JWT_SECRET` in the environment to a randomly generated value of at least 32 bytes. `.env.example` contains a placeholder only; replace it before starting the service. Optional settings are `JWT_ACCESS_TOKEN_SECONDS` (default `900`) and `JWT_REFRESH_TOKEN_DAYS` (default `30`). No signing key is embedded in the application configuration.
