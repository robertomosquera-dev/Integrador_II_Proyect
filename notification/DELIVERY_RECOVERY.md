# Entrega y recuperación

Kafka se reconoce por registro solo después de persistir la intención/diagnóstico en PostgreSQL. Los fallos de base de datos reintentan sin límite de recuperación que descarte el registro; los logs incluyen solo topic/partition/offset/tipo de excepción. No incluyen payloads ni códigos.

El dispatcher reserva con SKIP LOCKED, lease (60 s) y token de intento. Termina esa transacción antes de consultar User/Resend. Congela el JSON completo del proveedor y la dirección canónica, y confirma resultados mediante comparación del token. Un worker antiguo no sobrescribe la reserva nueva. Una caída después de aceptación externa se recupera reutilizando id de entrega y JSON congelado.

SENT significa aceptación de Resend, no recepción en bandeja. Resend retiene claves idempotentes 24 horas: fuera de esa ventana un resultado incierto puede duplicarse. No existe garantía exactamente una vez.

- 429, 5xx, timeout o respuesta ambigua: backoff, Retry-After y máximo configurado (10).
- Error permanente: DEAD.
- User no disponible: no se presupone vigencia; código pendiente hasta expiresAt, luego SUPPRESSED.
- Código utilizado/sustituido/vencido o identidad no verificable: SUPPRESSED.
- Apertura inicial de Account: SUPPRESSED; la bienvenida la origina USER_ACTIVATED.

Consultar únicamente metadatos, nunca código/HTML para informes:

```sql
SELECT id, notification_type, user_id, status, attempt_count,
       next_attempt_at, lease_until, last_error, provider_message_id
FROM notification_delivery ORDER BY created_at;
```

Para reprocesar una entrega informativa DEAD, revisar primero causa, destinatario, ventana del proveedor y JSON congelado. Conservar id/provider_payload; no reconstruir otro correo. No reactivar una reserva PROCESSING válida. Los códigos cuyo contenido fue purgado requieren regeneración legítima desde User, nunca desde Notification.

```sql
UPDATE notification_delivery
SET status='PENDING', next_attempt_at=now(), attempt_count=0, last_error=NULL
WHERE id='<id-revisado>' AND status='DEAD' AND purpose IS NULL
  AND source_payload IS NOT NULL;
```

Códigos: payload/HTML/JSON del proveedor se purgan al terminar o al detectar vencimiento; barrido cada 60 s además de la comprobación antes de enviar. Informativos: contenido/dirección/asunto se purgan a los 30 días. Metadatos de deduplicación permanecen 365 días y después se eliminan; no se garantiza deduplicación de reproducciones más antiguas.

La última comprobación de User y la aceptación externa no son atómicas. Un código puede utilizarse entre ambas; un correo ya aceptado no puede revocarse. Kafka verification tiene retención de cinco minutos y segmentos cortos; su limpieza física sigue el mantenimiento del broker y no sustituye la comprobación de vigencia.

Compatibilidad: Account v1 conserva date LocalDateTime con zona legacy explícita (NOTIFICATION_LEGACY_ZONE, por defecto America/Lima). Account v2 usa occurredAt con offset como fecha autoritativa y conserva date para lectores antiguos. Filas antiguas sin userId verificable se suprimen para revisión; jamás se confía en su email histórico para resolver otra identidad.
