"""Metadata-only failure reporting for the existing sensitive end-to-end runner."""
def pytest_runtest_makereport(item, call):
    if call.excinfo is not None:
        failures = getattr(item.config, '_notification_failures', [])
        name = item.originalname or item.name.partition('[')[0]
        failures.append(f'{item.path.name}::{name} {call.excinfo.type.__name__} line={call.excinfo.traceback[-1].lineno + 1}')
        item.config._notification_failures = failures


def pytest_terminal_summary(terminalreporter, exitstatus, config):
    for failure in getattr(config, '_notification_failures', []):
        terminalreporter.write_line('FAILED_SAFE ' + failure)
