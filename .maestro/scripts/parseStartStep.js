// Parse optional MAESTRO_START_STEP (e.g. "4" or "4.3" for future sub-steps)
// and optional MAESTRO_TEST_LOGIN_FROM_CLASSIC ("true" / "1").
// Defaults to step 1 and testLoginFromClassic = 0 when not provided (CI / full run).

var raw = (typeof MAESTRO_START_STEP !== 'undefined' && MAESTRO_START_STEP !== null && String(MAESTRO_START_STEP).trim() !== '')
    ? String(MAESTRO_START_STEP).trim()
    : '1';

var parts = raw.split('.');
for (var i = 0; i < parts.length; i++) {
    var value = parseInt(parts[i], 10);
    if (isNaN(value) || value < 1 || String(value) !== parts[i]) {
        throw "Fatal: invalid MAESTRO_START_STEP '" + raw + "' (expected positive dot-separated numbers, e.g. 4 or 4.2)";
    }
}

output.startStepRaw = raw;
output.startStep = parseInt(parts[0], 10);
output.startSubStep = parts.length > 1 ? parseInt(parts[1], 10) : 1;

var rawLoginFromClassic = (typeof MAESTRO_TEST_LOGIN_FROM_CLASSIC !== 'undefined' && MAESTRO_TEST_LOGIN_FROM_CLASSIC !== null)
    ? String(MAESTRO_TEST_LOGIN_FROM_CLASSIC).trim().toLowerCase()
    : '';
output.testLoginFromClassic = (rawLoginFromClassic === 'true' || rawLoginFromClassic === '1') ? 1 : 0;

var rawRunId = (typeof MAESTRO_RUN_ID !== 'undefined' && MAESTRO_RUN_ID !== null)
    ? String(MAESTRO_RUN_ID).trim()
    : '';
if (rawRunId !== '') {
    output.runId = rawRunId;
}
