-- Run manually after 20261202-001-create-openai-request-log has run.
-- Legacy rows keep project_id NULL and ai_prompt_log remains untouched.

START TRANSACTION;

INSERT INTO openai_request_log (
    id, prompt_code, input_tokens, output_tokens, cost_estimate,
    response_time_ms, created_at, provider, endpoint, project_id,
    feature_code, status, total_tokens
)
SELECT
    legacy.id, legacy.prompt_code, legacy.input_tokens, legacy.output_tokens,
    legacy.cost_estimate, legacy.response_time_ms, legacy.created_at,
    'openai', '/chat/completions', NULL, legacy.prompt_code, 'LEGACY',
    COALESCE(legacy.input_tokens, 0) + COALESCE(legacy.output_tokens, 0)
FROM ai_prompt_log legacy
WHERE NOT EXISTS (
    SELECT 1 FROM openai_request_log current_log
    WHERE current_log.id = legacy.id
);

COMMIT;
