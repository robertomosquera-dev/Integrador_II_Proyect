"""Browser helper invoked only by AccountUserSystem while its real services are alive.

Uses the installed WebDriver protocol without adding browser/test dependencies.
Credentials arrive on stdin; no request, token, profile or screenshot is retained.
"""
import json
import os
import shutil
import socket
import subprocess
import sys
import time
import urllib.request


def request(url, payload=None, method=None):
    body = None if payload is None else json.dumps(payload).encode()
    req = urllib.request.Request(url, body, {"Content-Type": "application/json"}, method=method)
    with urllib.request.urlopen(req, timeout=25) as response:
        return json.load(response).get("value")


PHASE = "startup"


def main():
    global PHASE
    data = json.load(sys.stdin)
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    driver = os.getenv("ACCOUNT_E2E_GECKODRIVER") or shutil.which("geckodriver")
    options = {"args": ["-headless"]}
    if os.getenv("ACCOUNT_E2E_FIREFOX"):
        options["binary"] = os.environ["ACCOUNT_E2E_FIREFOX"]
    base = f"http://127.0.0.1:{port}"
    with subprocess.Popen([driver, "--port", str(port)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) as process:
        session = None
        try:
            for _ in range(80):
                try:
                    request(base + "/status")
                    break
                except OSError:
                    time.sleep(.1)
            session = request(base + "/session", {"capabilities": {"alwaysMatch": {
                "browserName": "firefox", "moz:firefoxOptions": options}}})["sessionId"]
            root = base + "/session/" + session

            def js(script, *args):
                return request(root + "/execute/sync", {"script": script, "args": args})

            def wait(script, *args):
                deadline = time.monotonic() + 18
                while time.monotonic() < deadline:
                    result = js(script, *args)
                    if result:
                        return result
                    time.sleep(.15)
                raise AssertionError("Browser condition timed out")

            def select(service, path):
                js("""const s=document.querySelector('.download-url-wrapper select');
                    const option=[...s.options].find(o=>o.textContent.trim()===arguments[0]);
                    s.value=option.value; s.dispatchEvent(new Event('change',{bubbles:true}));""",
                    {"user": "User Service", "account": "Account", "transaction": "Transaction"}[service])
                wait("return window.ui.specSelectors.url().endsWith(arguments[0]) && !!document.querySelector('[data-path=\"'+arguments[1]+'\"]')", "/openapi/" + service, path)

            def operation(path):
                js("""window.testOperation=document.querySelector('[data-path="'+arguments[0]+'"]').closest('.opblock');
                    if (!window.testOperation.classList.contains('is-open')) (window.testOperation.querySelector('.opblock-summary-control') || window.testOperation.querySelector('.opblock-summary')).click();""", path)
                wait("return !!window.testOperation.querySelector('.try-out__btn')")
                js("window.testOperation.querySelector('.try-out__btn').click()")

            def execute():
                js("window.testOperation.querySelector('.execute').click()")
                wait("return !!window.testOperation.querySelector('.live-responses-table tbody td.response-col_status')")
                code = js("return window.testOperation.querySelector('.live-responses-table tbody td.response-col_status').textContent.trim().slice(0,3)")
                if code != "200":
                    print("Swagger operation HTTP status: " + code)
                    raise AssertionError("Unexpected operation status")

            if data.get("mode", "").startswith("admin"):
                from admin_browser import exercise_admin
                def phase(value):
                    global PHASE
                    PHASE = value
                    print("Admin phase: " + value, flush=True)
                exercise_admin(data, root, js, wait, request, phase)
                return

            request(root + "/url", {"url": data["gateway"] + "/docs"})
            wait("return !!window.ui && !!document.querySelector('.download-url-wrapper select')")
            PHASE = "login"
            select("user", "/auth/login/credentials/user")
            PHASE = "login form"
            operation("/auth/login/credentials/user")
            credentials = {k: data[k] for k in ("document", "password", "mac_id")}
            js("""const e=window.testOperation.querySelector('textarea');
                Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(e,arguments[0]);
                e.dispatchEvent(new Event('input',{bubbles:true}));""", json.dumps(credentials))
            PHASE = "login execute"
            execute()
            PHASE = "login response"
            token = wait("""const pre=window.testOperation.querySelector('.live-responses-table tbody .response-col_description .highlight-code pre');
                if (!pre) return null;
                try {return JSON.parse(pre.textContent).access_token} catch {return null}""")
            assert token
            PHASE = "authorize"
            js("document.querySelector('.auth-wrapper .authorize').click()")
            wait("return !!document.querySelector('.dialog-ux input')")
            js("""const e=document.querySelector('.dialog-ux input');
                Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,arguments[0]);
                e.dispatchEvent(new Event('input',{bubbles:true}));""", token)
            js("document.querySelector('.dialog-ux .authorize').click()")
            js("document.querySelector('.dialog-ux .btn-done').click()")
            for service, path in (("account", "/accounts/me/summary"), ("transaction", "/transfers/recipients/recent")):
                PHASE = service + " execution"
                select(service, path)
                assert js("return window.ui.authSelectors.authorized().getIn(['BearerAuth','value'])===arguments[0]", token)
                operation(path)
                execute()
                wait("return window.testOperation.querySelector('.curl-command')?.textContent.includes('Bearer '+arguments[0])", token)
            # Standard persistAuthorization also survives a full UI reload.
            PHASE = "reload"
            request(root + "/refresh", {})
            wait("return !!window.ui && window.ui.authSelectors.authorized().getIn(['BearerAuth','value'])===arguments[0]", token)
            print("Swagger browser: real login, Authorize, Account/Transaction Try it out and reload passed")
        finally:
            if session:
                try:
                    request(base + "/session/" + session, method="DELETE")
                except OSError:
                    pass
            process.terminate()


if __name__ == "__main__":
    try:
        main()
    except Exception as failure:
        # WebDriver error payloads and page source can contain credentials or JWT.
        print("Swagger browser failed in " + PHASE + ": " + type(failure).__name__)
        sys.exit(1)
