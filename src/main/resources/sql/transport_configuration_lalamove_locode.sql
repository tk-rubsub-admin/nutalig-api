-- Set the default Bangkok locode for existing Lalamove configurations.
-- Run manually after confirming the target rows.

UPDATE nutalig.transport_configuration
SET settings_json = '{"locode":"TH BKK"}'
WHERE provider = 'LALAMOVE'
  AND (settings_json IS NULL OR TRIM(settings_json) = '');

UPDATE nutalig.transport_configuration
SET settings_json = JSON_SET(settings_json, '$.locode', 'TH BKK')
WHERE provider = 'LALAMOVE'
  AND JSON_VALID(settings_json)
  AND JSON_TYPE(settings_json) = 'OBJECT'
  AND (
      JSON_EXTRACT(settings_json, '$.locode') IS NULL
      OR JSON_UNQUOTE(JSON_EXTRACT(settings_json, '$.locode')) = ''
  );

-- Review any non-empty invalid JSON before running the application:
-- SELECT id, provider, account_code, settings_json
-- FROM nutalig.transport_configuration
-- WHERE provider = 'LALAMOVE'
--   AND TRIM(COALESCE(settings_json, '')) <> ''
--   AND NOT JSON_VALID(settings_json);
