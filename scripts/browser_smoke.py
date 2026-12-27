"""使用临时工作目录、独立数据库和随机本地端口演练五种角色。需先执行 mvn clean verify。"""
import os
import re
import subprocess
import tempfile
import time
from pathlib import Path

from playwright.sync_api import expect, sync_playwright

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / "target" / "ai-triage-1.0.0.jar"


def exercise(url, accounts):
    errors = []
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel=os.getenv("BROWSER_CHANNEL", "chrome"), headless=True)

        def login(account, mobile=False):
            page = browser.new_page(viewport={"width": 390 if mobile else 1280, "height": 844})
            page.on("pageerror", lambda error: errors.append(str(error)))
            page.on("dialog", lambda dialog: dialog.accept())
            page.goto(url + ("/" if account.startswith("PATIENT.") else "/staff.html"))
            page.fill("#code", account + "=" + accounts[account])
            page.press("#code", "Enter")
            expect(page.locator("#logout")).to_be_visible()
            return page

        def check_width(page):
            assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth"), page.url

        patient = login("PATIENT.1", mobile=True)
        expect(patient.locator("#homeNext")).to_contain_text("张明")
        check_width(patient)
        patient.click("[data-go=triage]")
        patient.fill("#answerInput", "胸痛半小时不缓解，出冷汗")
        patient.press("#answerInput", "Enter")
        expect(patient.locator(".call-btn")).to_have_attribute("href", "tel:120")
        expect(patient.locator("#goBookingFromTriage")).to_have_count(0)
        patient.click("#restartTriage")
        patient.fill("#answerInput", "咳嗽")
        patient.click("#sendAnswer")
        expect(patient.locator("[data-option]").first).to_be_visible()
        patient.click("#skipTriage")
        patient.click('[data-dept-name="心血管内科"]')
        patient.click('[data-doctor-id="1"]')
        date = patient.locator(".date-chip").nth(2)
        visit_date = date.get_attribute("data-date")
        date.click()
        patient.locator(".slot:enabled").first.click()
        patient.click("#confirmBook")
        expect(patient.locator("#credential")).to_contain_text(visit_date)
        patient.click("#credential [data-quick=appointments]")
        expect(patient.locator("#appointmentList")).to_contain_text(visit_date)
        check_width(patient)

        manager = login("MANAGER.301")
        manager.fill("#staffDate", visit_date)
        manager.click("#loadSchedulesBtn")
        row = manager.locator("#staffScheduleList tr").filter(has_text=visit_date).filter(has_text="张明").first
        row.locator("[data-quota]").click()
        manager.fill("#quotaInput", "11")
        manager.click("#quotaForm [type=submit]")
        expect(row).to_contain_text("1/11")
        row.locator("[data-suspend-id]").click()
        expect(manager.locator("#scheduleFeedback")).to_contain_text("张伟")
        expect(row.locator("[data-reopen]")).to_be_visible()
        patient.click("#refreshAppointments")
        patient.click("[data-action=rebook]")
        expect(patient.locator("#doctorList")).to_contain_text("张明")
        row.locator("[data-reopen]").click()
        expect(row.locator("[data-suspend-id]")).to_be_visible()
        manager.set_viewport_size({"width": 390, "height": 844})
        check_width(manager)
        manager.route("**/api/stats/appointments?*", lambda route: route.fulfill(
            status=503, json={"code": 503, "message": "统计暂不可用"}), times=1)
        manager.click("[data-tab=stats]")
        manager.locator("#staffStats").get_by_role("button", name="重试").click()
        expect(manager.locator("#staffStats .kpi")).to_have_count(6)
        check_width(manager)

        patient.click("[data-tab=mine]")
        patient.click("[data-sub=reports]")
        patient.locator("[data-report-id]").first.click()
        patient.click("#viewReading")
        expect(patient.locator("#reportReadingCard")).to_be_visible()
        patient.select_option("#reportVisitor", index=1)
        expect(patient.locator("#reportReadingCard")).to_be_hidden()
        patient.click("#elderToggle")
        check_width(patient)
        patient.click("#logout")
        expect(patient.locator("#code")).to_be_visible()

        doctor = login("DOCTOR.1")
        doctor.click("[data-tab=patients]")
        doctor.fill("#patientSearch", "张伟")
        expect(doctor.locator("#staffAppointmentList")).to_contain_text("张伟")
        doctor.click("[data-tab=reports]")
        doctor.locator("[data-staff-report-id]").first.click()
        expect(doctor.locator("#staffReportDetailCard")).to_be_visible()
        nurse = login("NURSE.201")
        nurse.click("[data-tab=patients]")
        expect(nurse.locator("[data-tab=reports]")).to_be_hidden()
        admin = login("ADMIN.401")
        expect(admin.locator("#staffStats .kpi")).to_have_count(6)
        expect(admin.locator("[data-tab=patients]")).to_be_hidden()
        browser.close()
    assert not errors, errors


def run(work):
    java = str(Path(os.environ["JAVA_HOME"]) / "bin" / "java") if "JAVA_HOME" in os.environ else "java"
    log = work / "server.log"
    codes = work / "keys" / "accounts.properties"
    env = {key: val for key, val in os.environ.items() if not key.startswith(("SPRING_", "AITRIAGE_"))}
    with log.open("wb") as output:
        process = subprocess.Popen([java, "-jar", str(JAR), "--server.port=0", "--server.address=127.0.0.1",
                                    "--aitriage.jobs.enabled=false"], cwd=work, env=env,
                                   stdout=output, stderr=subprocess.STDOUT)
        try:
            for _ in range(180):
                text = log.read_text(encoding="utf-8", errors="replace")
                match = re.search(r"Tomcat started on port (\d+)", text)
                if match and codes.exists():
                    accounts = dict(line.split("=", 1) for line in codes.read_text().splitlines()
                                    if not line.startswith("#") and "=" in line)
                    if "ADMIN.401" in accounts:
                        exercise("http://127.0.0.1:" + match.group(1), accounts)
                        print("Five-role browser smoke test passed.")
                        return
                if process.poll() is not None:
                    break
                time.sleep(0.5)
            raise RuntimeError(text[-1800:])
        finally:
            process.terminate()
            process.wait(timeout=20)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="triage-") as directory:
        run(Path(directory))
