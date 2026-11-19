# Public guest website — Batch 1

Stage 3 Batch 1 adds the public property and cabin API plus a Next.js guest website in `frontend/`. The pages use live backend responses; no production listing, price, or availability fixture is bundled in the frontend.

## Start locally

Requirements: Node.js 20.9 or newer, npm, Java 21, Maven, Docker Desktop, and the backend's existing local configuration. Do not point tests at the development database. Backend integration tests use PostgreSQL 16 Testcontainers when `SMARTKEY_TEST_DB_URL` is unset.

```powershell
docker compose up -d postgres
mvn spring-boot:run
cd frontend
Copy-Item .env.example .env.local
npm ci
npm run dev
```

The frontend is served at `http://localhost:3000` and the backend at `http://localhost:8080`. Browser API calls use the Next.js same-origin `/api` rewrite. `SMARTKEY_API_URL` sets the rewrite destination and defaults to `http://localhost:8080`. This variable is an address, not a credential. Never put backend credentials or secret keys in `NEXT_PUBLIC_*` variables.

## Public routes

| Route | Purpose |
|---|---|
| `/p/{propertySlug}` | Public property profile, featured cabins, policies and search. |
| `/p/{propertySlug}/cabins/{cabinId}` | Cabin detail, server availability calendar, backend quote and booking form. |
| `/p/{propertySlug}/search?checkIn=YYYY-MM-DD&checkOut=YYYY-MM-DD&guests=2` | Backend-filtered public cabin search. |
| `/reservations/{token}` | No-store guest reservation details and policy-allowed cancellation. |

The application API remains the source of property content, available payment methods, prices, and availability. Reservation dates are converted from the property's local check-in/check-out times and timezone to instants before submission. The guest must accept the displayed current terms and cancellation policy. The API stores their version and text snapshots with the reservation. A new public request is `PENDING`; D2 confirmation continues to be scheduled only when the owner confirms it.

The guest reservation page receives only the existing opaque reservation token. It does not show owner or reservation IDs, guest email, or access PINs. It is marked `no-store`, `no-referrer`, and `noindex`. Payment status is `NOT_RECORDED` until the owner records a payment; it then becomes `PARTIAL`, `DEPOSIT_PAID` or `PAID` and the page shows it in Romanian ("Neplătit", "Plătit parțial", "Avans plătit", "Achitat"). The deposit amount and due dates are not shown on the guest page. No payment processor is part of Batch 1.

## Owner profile and cabin image API

All owner endpoints require the existing owner JWT. The profile endpoint operates on the authenticated owner's own property:

- `GET/PUT /api/properties/me/public-profile`
- `POST /api/cabins/{cabinId}/images` with multipart field `file`
- `GET /api/cabins/{cabinId}/images`
- `PUT /api/cabins/{cabinId}/images/order` with `{ "photoIds": ["..."] }`
- `DELETE /api/cabins/{cabinId}/images/{photoId}`

Images must contain valid JPEG or PNG data and be no larger than 5 MiB. Width and height are limited to 8,000 pixels each and total decoded image area to 20 million pixels. A cabin can have at most 100 images. The application checks dimensions before decoding, generates a UUID-based storage name, and does not use the client filename as a path. Metadata and ordering are stored in PostgreSQL. The public image endpoint only serves images belonging to active cabins under visible properties.

Local development stores files under `./.smartkey-uploads` by default. Set `SMARTKEY_MEDIA_STORAGE_PATH` to a persistent directory outside source control before starting the backend. The upload folder is ignored by Git. This local filesystem adapter is intended for the current prototype; production deployment needs a persistent, backed-up volume mounted at the configured path. Image bytes are not included in the database backup.

## Validation

```powershell
#backend, including Testcontainers PostgreSQL 16 integration tests
mvn clean verify

#frontend checks
cd frontend
npm run lint
npm run typecheck
npm test
npm run build
npm run test:e2e
```

The browser E2E uses an isolated local mock API fixture. Backend/PostgreSQL integration tests exercise persisted booking behavior. Automated mail delivery uses the existing test sender and never sends real SMTP mail.
