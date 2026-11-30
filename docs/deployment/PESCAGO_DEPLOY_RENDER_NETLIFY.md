# PescaGo — Despliegue (Render + Netlify + Supabase + Gemini)

> Guía operativa del paso 8 (HU-08 en producción). **No contiene secretos:** los valores reales van solo en el panel de Render.

## 1. Piezas

| Pieza | Dónde | Se despliega desde |
|-------|-------|--------------------|
| Backend Spring Boot (Docker) | Render — Web Service | rama `main` del repo backend (`Dockerfile`) |
| Base de datos PostgreSQL | Render — PostgreSQL | — |
| Frontend Angular | Netlify | rama `main` del repo frontend |
| Archivos de documentos (HU-08) | Supabase Storage, bucket privado `carrier-documents` | — |
| Lectura de documentos con IA | Google Gemini API | — |

## 2. Flujo de entrega

1. Todo cambio entra a `develop` por PR. **GitHub Actions** (`.github/workflows/ci.yml`) corre en cada PR:
   - Backend: `./mvnw verify` (todas las pruebas, H2 + adaptadores en memoria) y construcción de la imagen Docker.
   - Frontend: `ng test` en Chrome headless y `ng build --configuration production`.
2. Para publicar: PR `develop → main`. Solo se fusiona con CI en verde.
3. Render y Netlify construyen desde `main`. Si el auto-deploy de Render está desactivado: *Manual Deploy → Deploy latest commit*.
4. La imagen Docker vuelve a ejecutar las pruebas al construirse (`Dockerfile`, sin `-DskipTests`): un build roto no llega a producción.
   Solo como salida de emergencia se puede construir con `--build-arg SKIP_TESTS=true`.

## 3. Variables de entorno del backend en Render

*Render → servicio backend → Environment.* Ninguna de estas va en el repositorio.

| Variable | Valor | Notas |
|----------|-------|-------|
| `DATASOURCE_URL` | `jdbc:postgresql://<host interno>:5432/<base>` | Usar el **hostname interno** de Render. Spring necesita el prefijo `jdbc:postgresql://`, no la URL `postgres://` que muestra Render. |
| `DATASOURCE_USER` | usuario de la base | |
| `DATASOURCE_PASSWORD` | contraseña de la base | |
| `JWT_SECRET` | 48 bytes aleatorios en Base64 | Mínimo 32 bytes. Generar con `openssl rand -base64 48` (Git Bash). No reutilizar el de desarrollo. |
| `FRONTEND_URL` | URL de Netlify, p. ej. `https://<sitio>.netlify.app` | Exacta, **sin `/` final**: es el único origen permitido por CORS. |
| `REVIEWER_EMAIL` | correo de la cuenta revisora | Se crea al arrancar. |
| `REVIEWER_PASSWORD` | contraseña ≥ 8 caracteres | Si cambia, se rota al siguiente arranque. |
| `STORAGE_PROVIDER` | `supabase` | Con `memory` los archivos se pierden en cada reinicio. |
| `SUPABASE_URL` | `https://<proyecto>.supabase.co` | |
| `SUPABASE_SERVICE_KEY` | secret key `sb_secret_...` | Solo en el backend; **nunca** en el frontend. |
| `SUPABASE_BUCKET` | `carrier-documents` | Bucket **privado**. |
| `AI_EXTRACTION_PROVIDER` | `gemini` | `fake` para demos sin IA. |
| `GEMINI_API_KEY` | API key de Google AI Studio | |
| `GEMINI_MODEL` | `gemini-3.8-flash` | Si hay muchos 503, probar `gemini-3.6-flash`. |
| `GEMINI_THINKING_LEVEL` | `low` | Vacío = valor por defecto del modelo (más lento). |
| `AI_EXTRACTION_TIMEOUT_MS` | `90000` | |
| `FLYWAY_ENABLED` | `false` | Ver sección 5. |
| `BLOCKCHAIN_ENABLED` | `false` | Salvo que el nodo de blockchain esté desplegado. |

`PORT` lo inyecta Render; la aplicación lo lee (`server.port=${PORT:...}`).

### Privacidad (Gemini)

En la capa **gratuita** de la API de Gemini, Google puede usar el contenido enviado para mejorar sus productos y puede haber revisión humana.
Con la capa gratuita, usar **solo documentos ficticios o de prueba** (p. ej. los SOAT de demostración). Para documentos reales de transportistas,
activar facturación (capa de pago) antes de abrir el servicio, o desplegar con `AI_EXTRACTION_PROVIDER=fake`.

## 4. Frontend en Netlify

- Build command: `npm run build` (usa `enviroment.prod.ts`, que apunta a la URL de Render).
- Publish directory: `dist/pescago-frontend/browser`.
- `netlify.toml` ya redirige todas las rutas a `index.html` (rutas de Angular como `/reviewer/documents/5`).
- Si cambia la URL del backend en Render, actualizar `src/enviroments/enviroment.prod.ts`.

## 5. Esquema de base de datos (decisión)

- La base de Render tiene el **baseline de Flyway** en versión 1 (ver `docs/architecture/PESCAGO_FLYWAY_BASELINE_EXECUTION_RECORD.md`).
- Para este despliegue se mantiene `FLYWAY_ENABLED=false` y `spring.jpa.hibernate.ddl-auto=update`: Hibernate crea las tablas nuevas
  de HU-08 (`carrier_documents`, `carrier_document_fields`, `carrier_document_observations`, `document_review_events`) sin tocar las existentes.
- Pasar a Flyway (`V2`, `V3`) + `ddl-auto=validate` queda como mejora posterior, con respaldo previo de la base y ensayo en una copia.

## 6. Verificación después de desplegar

1. Logs de Render al arrancar:
   - `Document storage: Supabase bucket 'carrier-documents'.`
   - `Document extraction: Gemini model '...' (thinking level: LOW).`
   - `Reviewer account created.` (primer arranque) o ninguna advertencia del revisor.
   - `Started PescagoBackendApplication`.
2. Iniciar sesión en Netlify como transportista → *Mis documentos* → subir un SOAT de prueba → ver datos leídos por la IA.
3. Iniciar sesión como revisor → bandeja → abrir el documento → ver el PDF → registrar una decisión.
4. Como emprendedor → *Buscar transportistas* → ver la etiqueta de documentación.
5. Si el navegador muestra errores de CORS: revisar `FRONTEND_URL` (exacta, sin `/` final).

## 7. Reversión

- Render: *Events → Rollback* al despliegue anterior.
- Netlify: *Deploys → Publish deploy* del anterior.
- Las tablas nuevas de HU-08 no afectan a las versiones anteriores del backend (no usan esas tablas).

## 8. Limitaciones conocidas

- En el plan gratuito de Render el servicio se duerme tras un periodo sin tráfico: la primera petición puede tardar ~1 minuto.
- Gemini puede responder 503/429 en horas de alta demanda: el documento queda «Ilegible» con un mensaje claro y el transportista lo vuelve a subir.
