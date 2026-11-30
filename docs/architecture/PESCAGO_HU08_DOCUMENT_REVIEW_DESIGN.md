# PescaGo — HU-08 Revisión documental asistida por IA (diseño)

> **Ciclo:** 2026-20 · **Historia:** HU-08 (Must, WSJF 4,88) · **Tarjetas:** HU-08a (carga y extracción), HU-08b (observaciones y revisión humana)
> **Fecha:** 2026-11-29 · **Estado:** diseño aprobado, sin código todavía.
> **Fuentes:** informe TP1 (secciones 1.5, 1.6, 2.6, 3.2, 5.10 y 5.11) y el estilo del módulo `fleet` existente.

---

## 1. Historia y criterios de aceptación

**HU-08.** Como transportista, quiero cargar documentos y recibir una revisión asistida por IA para corregir observaciones y obtener un estado documental revisado por una persona.

| # | Criterio | Origen |
|---|----------|--------|
| CA-1 | Un usuario autorizado (rol `CARRIER`) carga un archivo permitido (PDF, JPG o PNG, hasta 5 MB). | Tarjeta HU-08a |
| CA-2 | El sistema extrae los campos del documento y los muestra para revisión, conservando el vínculo al archivo original. | Tarjeta HU-08a |
| CA-3 | Si el archivo es inválido o ilegible, se muestra un error visible y el documento queda `ILLEGIBLE`. | Calidad HU-08a |
| CA-4 | Las reglas generan observaciones (vencido, placa no coincide, campos faltantes, baja confianza). | HU-08b |
| CA-5 | **Ninguna aprobación es automática:** solo un usuario `REVIEWER` puede aprobar, observar o rechazar. | Calidad HU-08a |
| CA-6 | Cada transición queda auditada (actor, estado anterior, estado nuevo, hora). | 2.6 / 5.10 |
| CA-7 | El empresario ve un resumen del estado documental del transportista, con su alcance y fecha; no equivale a una certificación oficial. | 1.5 / HU-02 |

## 2. Decisiones

| Tema | Decisión | Motivo |
|------|----------|--------|
| Motor de extracción | LLM con visión, detrás de `DocumentExtractionPort` (proveedor inicial: Gemini, por su capa gratuita) | Es el que mejor extrae de fotos de celular y se puede cambiar de proveedor sin tocar el dominio. |
| Almacenamiento | Supabase Storage, bucket privado `carrier-documents`; descarga mediante el backend o una URL firmada de corta duración | El disco de Render es efímero. |
| Tipos de documento | `SOAT`, `VEHICLE_REGISTRATION` (tarjeta de propiedad), `DRIVER_LICENSE`, `SANITARY_CERTIFICATE` (habilitación sanitaria) | Alcance acordado para el MVP. |
| Rol revisor | Nuevo `Role.REVIEWER` (la cadena heredada es `reviewer`); usuario creado al arrancar desde `REVIEWER_EMAIL` y `REVIEWER_PASSWORD` | No guarda credenciales en el repo. |
| Extracción | Síncrona, con timeout configurable | Es suficiente para el piloto y más simple para la demo. |
| API | Solo `/api/v2` con JWT, salvo el resumen público de lectura para el flujo v1 del empresario | Coherente con el plan v2. |

## 3. Modelo de dominio (`pe.upc.pescagobackend.documentreview`)

```
CarrierDocument (agregado raíz)
 ├─ carrierId: Long                 (FK carriers)
 ├─ vehicleId: Long?                (FK fleet_vehicles; obligatorio en SOAT, tarjeta de propiedad y habilitación sanitaria)
 ├─ documentType: DocumentType
 ├─ status: DocumentStatus
 ├─ version: int                    (cada nueva subida del mismo tipo y vehículo incrementa la versión)
 ├─ file: StoredFile (VO)           originalFilename, contentType, sizeBytes, storageKey, sha256
 ├─ expiresAt: LocalDate?
 ├─ extraction: ExtractionMetadata  engine, model, durationMs, errorMessage
 ├─ fields: List<ExtractedField>    key, extractedValue, confidence, correctedValue
 ├─ observations: List<DocumentObservation>  code, severity (INFO|WARNING|BLOCKING), message
 └─ decision: ReviewDecision?       reviewerUserId, decision, comment, decidedAt

DocumentReviewEvent (tabla de auditoría, append-only)
 documentId, actorUserId, actorRole, action, fromStatus, toStatus, detail, occurredAt
```

### Campos esperados por tipo

| Tipo | Campos |
|------|--------|
| SOAT | `plate`, `policyNumber`, `insurer`, `validFrom`, `validTo` |
| VEHICLE_REGISTRATION | `plate`, `brand`, `model`, `ownerName`, `ownerDocument` |
| DRIVER_LICENSE | `licenseNumber`, `holderName`, `category`, `validTo` |
| SANITARY_CERTIFICATE | `certificateNumber`, `plate`, `issuer`, `validTo` |

## 4. Estados y transiciones

```
UPLOADED ─► (extracción) ─┬─► PENDING_REVIEW ─► (revisor) ─┬─► APPROVED ─► (vencimiento) ─► EXPIRED
                          │        ▲                       ├─► OBSERVED ─► corrige campos ┐
                          └─► ILLEGIBLE ─► nueva versión   └─► REJECTED                    │
                                   ▲                                                      │
                                   └──────────── nueva versión / PENDING_REVIEW ◄─────────┘
```

| Desde | Acción | Actor | Hacia |
|-------|--------|-------|-------|
| — | subir | CARRIER | UPLOADED |
| UPLOADED | extracción correcta | sistema | PENDING_REVIEW |
| UPLOADED | extracción fallida o archivo ilegible | sistema | ILLEGIBLE |
| PENDING_REVIEW | aprobar | REVIEWER | APPROVED |
| PENDING_REVIEW | observar (comentario obligatorio) | REVIEWER | OBSERVED |
| PENDING_REVIEW | rechazar (comentario obligatorio) | REVIEWER | REJECTED |
| OBSERVED | corregir campos | CARRIER | PENDING_REVIEW |
| APPROVED | `expiresAt` < hoy (se evalúa al consultar) | sistema | EXPIRED |
| UPLOADED, ILLEGIBLE, PENDING_REVIEW, OBSERVED | el transportista sube una versión más nueva del mismo documento (tipo + vehículo) | CARRIER | SUPERSEDED |

`SUPERSEDED` es final: la versión sale de la bandeja, no se puede corregir ni decidir y el historial registra `replacedByVersion=N`. Las versiones `APPROVED` y `REJECTED` no se reemplazan: son parte de la auditoría.

Cualquier otra transición lanza `InvalidDocumentTransitionException` (HTTP 409).

### Estado documental del transportista (lectura derivada, HU-02)

| Resumen | Condición |
|---------|-----------|
| `REVIEWED` | Todos los tipos cargados están `APPROVED` y vigentes (incluye fecha y alcance). |
| `IN_REVIEW` | Hay al menos uno en `PENDING_REVIEW` y ninguno observado o rechazado. |
| `WITH_OBSERVATIONS` | Hay al menos uno `OBSERVED`, `REJECTED`, `ILLEGIBLE` o `EXPIRED`. |
| `NO_DOCUMENTS` | No hay documentos. |

## 5. Reglas de observación (sin IA, deterministas)

| Código | Severidad | Regla |
|--------|-----------|-------|
| `MISSING_FIELD` | BLOCKING | Falta un campo obligatorio para el tipo. |
| `EXPIRED` | BLOCKING | `validTo` es anterior a hoy. |
| `EXPIRES_SOON` | WARNING | `validTo` cae dentro de los próximos 30 días. |
| `PLATE_MISMATCH` | BLOCKING | La placa extraída no coincide con la del vehículo asociado (normalizada con `FleetPlateRules`). |
| `INVALID_PLATE_FORMAT` | WARNING | La placa no pasa `FleetPlateRules`. |
| `LOW_CONFIDENCE` | WARNING | La confianza del campo es menor a 0,70. |
| `NAME_MISMATCH` | INFO | El titular de la tarjeta de propiedad no se parece al nombre registrado del transportista. |
| `INVALID_DATE` | BLOCKING | Una fecha no se puede leer como `yyyy-MM-dd` ni como `dd/MM/yyyy`. |
| `WRONG_DOCUMENT_TYPE` | BLOCKING | La IA indica que el archivo no es del tipo declarado. No desaparece corrigiendo campos: hay que subir el archivo correcto. |

«Hoy» se calcula en `America/Lima` (Render corre en UTC). `EXPIRES_SOON` usa una ventana de 30 días; `LOW_CONFIDENCE`, un umbral de 0,70, y no se aplica a valores corregidos por el transportista.

### Extracción con Gemini (paso 4)

- Endpoint `v1beta/models/{GEMINI_MODEL}:generateContent` (por defecto `gemini-3.8-flash`), cabecera `x-goog-api-key`, archivo en `inline_data` y salida con `generationConfig.responseFormat.text` (JSON schema) y `thinkingConfig.thinkingLevel` (`GEMINI_THINKING_LEVEL`, por defecto `low`: leer campos requiere poco razonamiento y así la latencia queda lejos del timeout).
- La respuesta se valida: se descartan claves desconocidas o duplicadas, la confianza se acota a [0, 1] y los valores se recortan. `legible=false` → `ILLEGIBLE` con el motivo.
- Errores del proveedor (429/5xx/timeout/red) → `ILLEGIBLE` con «servicio de IA no disponible»; el transportista vuelve a subir.
- Cualquier otro error inesperado del extractor también deja el documento en `ILLEGIBLE` (motor `unknown`); nunca un 500 ni un documento atascado en `UPLOADED`.
- El prompt pide tratar el texto del documento como dato (mitigación de prompt injection).
- **Privacidad:** en la capa gratuita de Gemini, Google puede usar el contenido para mejorar sus productos y personas pueden revisarlo. Para pruebas usar documentos ficticios; para el piloto con transportistas reales, usar un proyecto con facturación activa (servicio de pago) o pedir consentimiento explícito.

## 6. API

| Método | Ruta | Rol | Respuesta |
|--------|------|-----|-----------|
| POST | `/api/v2/documents` (multipart: `file`, `documentType`, `vehicleId?`) | CARRIER | 201 + documento con campos y observaciones |
| GET | `/api/v2/documents/me` | CARRIER | Lista de documentos propios (última versión por tipo y vehículo) |
| GET | `/api/v2/documents/{id}` | CARRIER (propio) o REVIEWER | Detalle |
| GET | `/api/v2/documents/{id}/file` | CARRIER (propio) o REVIEWER | Archivo (stream) |
| PUT | `/api/v2/documents/{id}/fields` | CARRIER (propio) | Campos corregidos; recalcula las observaciones; `OBSERVED` pasa a `PENDING_REVIEW` |
| GET | `/api/v2/review/documents?status=&page=&size=` | REVIEWER | Cola paginada (default `PENDING_REVIEW`, más antiguos primero, máx. 100 por página) con nombre del transportista, placa registrada del vehículo y número de observaciones bloqueantes |
| GET | `/api/v2/review/documents/{id}` | REVIEWER | `{document, carrierName, vehiclePlate}`: detalle con el contexto que el revisor necesita para comparar |
| POST | `/api/v2/review/documents/{id}/decision` | REVIEWER | `{decision: APPROVED\|OBSERVED\|REJECTED, comment}` |
| GET | `/api/v2/documents/{id}/history` | CARRIER (propio) o REVIEWER | Auditoría: acción, estados, rol del actor, fecha (sin ids de usuario) |
| GET | `/api/v2/review/metrics?days=30` | REVIEWER | KPIs: pendientes, decisiones, tasa de aprobación, horas hasta la primera decisión, correcciones por documento |
| GET | `/api/v1/carriers/{id}/document-status` | público | Resumen sin archivos ni datos personales (incluye aviso: no reemplaza certificación oficial) |
| GET | `/api/v1/carriers/document-status?carrierIds=1,2,3` | público | Lo mismo para hasta 100 transportistas (pantalla de búsqueda HU-02) |

Errores: 400 (validación), 403 (rol), 404 (no existe o es de otro transportista), 409 (transición inválida), 413 (archivo > 5 MB), 415 (los bytes no son PDF/JPG/PNG), 502 (falla de Supabase). Un archivo **ilegible** no es error HTTP: responde 201 con `status: ILLEGIBLE` y `extraction.error`, para que el frontend lo muestre (CA-3).

## 7. Persistencia (Flyway `V3__add_document_review.sql`)

Tablas: `carrier_documents`, `carrier_document_fields`, `carrier_document_observations` y `document_review_events`. Índices: `(carrier_id, document_type, vehicle_id, version)` y `(status)`.

> **Atención:** en producción (Render) el esquema sigue creándose con `ddl-auto=update` y `FLYWAY_ENABLED` no está definido. La V3 se escribe igual para dejar el esquema versionado. Antes del redespliegue (paso 8) hay que decidir si se activa Flyway en Render, con respaldo previo de la base.

## 8. Configuración (variables de entorno, sin valores en el repo)

| Variable | Uso |
|----------|-----|
| `REVIEWER_EMAIL`, `REVIEWER_PASSWORD` | Crear o asegurar el usuario revisor al arrancar |
| `SUPABASE_URL`, `SUPABASE_SERVICE_KEY`, `SUPABASE_BUCKET` (default `carrier-documents`) | Almacenamiento |
| `AI_EXTRACTION_PROVIDER` (`gemini` \| `fake`), `GEMINI_API_KEY`, `GEMINI_MODEL` (default `gemini-3.8-flash`), `GEMINI_THINKING_LEVEL` (default `low`; vacío = valor del modelo), `AI_EXTRACTION_TIMEOUT_MS` (default 90000) | Extracción |
| `DOCUMENTS_MAX_SIZE_MB` (default 5) | Límite de subida |
| `STORAGE_PROVIDER` (`memory` \| `supabase`) | `memory` solo para local y pruebas; en Render debe ser `supabase` |

`spring.servlet.multipart.max-file-size` se alinea con `DOCUMENTS_MAX_SIZE_MB`. Los logs nunca incluyen el contenido del archivo ni los valores extraídos (criterio «sin datos privados en logs», 5.10).

## 9. Plan por pasos

| Paso | Entregable | Hecho cuando |
|------|------------|--------------|
| 1 | Este documento | Revisado por el equipo |
| 2 | `Role.REVIEWER`, bootstrap del revisor, V3, entidades, enums y máquina de estados | Pruebas de dominio en verde |
| 3 | `FileStoragePort` (Supabase y memoria), endpoints del transportista, extractor `fake` | Pruebas de integración de subida (válido, tipo prohibido, > 5 MB) |
| 4 | `GeminiDocumentExtractionAdapter` + motor de reglas | Prueba con diez documentos; meta de precisión ≥ 85 % (experimento 5.10) |
| 5 | Endpoints del revisor, auditoría y resumen de estado documental | Flujo completo probado con JWT por rol |
| 6 | Frontend: «Mis documentos» del transportista | Flujo manual subir → observar → corregir |
| 7 | Frontend: bandeja del revisor + etiqueta en la búsqueda (HU-02) | Demo de punta a punta |
| 8 | GitHub Actions (build + test), Dockerfile sin `-DskipTests`, variables en Render, redespliegue | Prueba de humo de la historia de operaciones HU-08 |
