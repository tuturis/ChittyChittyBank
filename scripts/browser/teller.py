"""Use the browser's noVNC canvas for all teller input and assertions."""

import csv
import io
import re
import subprocess
import time
from pathlib import Path

from PIL import Image
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.action_chains import ActionChains
from selenium.webdriver.common.actions.action_builder import ActionBuilder
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support import expected_conditions as until
from selenium.webdriver.support.ui import WebDriverWait


EVIDENCE = Path("/evidence")


def read_pixels(image, scale, *tesseract_options):
    image = image.convert("L").resize((image.width * scale, image.height * scale), Image.Resampling.LANCZOS)
    scaled = io.BytesIO()
    image.save(scaled, format="PNG")
    result = subprocess.run(
        ["tesseract", "stdin", "stdout", *tesseract_options],
        input=scaled.getvalue(), capture_output=True, check=True, timeout=20,
    )
    return result.stdout.decode()


def visible_words(screenshot):
    """Map the text on the remote desktop to positions in the browser viewport."""
    data = read_pixels(Image.open(io.BytesIO(screenshot)), 2, "--psm", "11", "tsv")
    words = []
    for row in csv.DictReader(io.StringIO(data), delimiter="\t", quoting=csv.QUOTE_NONE):
        word = row["text"].strip().strip("|[]").casefold()
        if word:
            x = (int(row["left"]) + int(row["width"]) / 2) / 2
            y = (int(row["top"]) + int(row["height"]) / 2) / 2
            words.append((word, round(x), round(y)))
    return words


def wait_for_words(driver, *patterns, timeout=25):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        screenshot = driver.get_screenshot_as_png()
        words = visible_words(screenshot)
        matches = [[(x, y) for word, x, y in words if re.fullmatch(pattern, word)]
                   for pattern in patterns]
        if all(matches):
            return screenshot, matches
        time.sleep(0.5)
    raise AssertionError(f"Expected {patterns} in the browser. Last screen: {[word for word, _, _ in words]}")


def click(driver, point):
    actions = ActionBuilder(driver)
    actions.pointer_action.move_to_location(*point)
    actions.pointer_action.click()
    actions.perform()


def test_teller(driver):
    driver.get("http://127.0.0.1:6080/")
    wait = WebDriverWait(driver, 30)
    wait.until(until.element_to_be_clickable((By.ID, "noVNC_connect_button"))).click()
    wait.until(until.visibility_of_element_located((By.ID, "noVNC_password_input"))).send_keys("vscode")
    driver.find_element(By.ID, "noVNC_credentials_button").click()
    wait.until(until.visibility_of_element_located((By.CSS_SELECTOR, "#noVNC_container canvas")))

    # JavaFX elides the end of "Oil platform-Kiosk" in the closed combo box.
    _, (branch, employee, enter) = wait_for_words(driver, r"platform-ki.*", "larevar", "enter", timeout=120)
    for combo in (branch, employee):
        click(driver, combo[0])
        ActionChains(driver).send_keys(Keys.HOME, Keys.ENTER).perform()
    click(driver, enter[0])

    _, (dni, find) = wait_for_words(driver, "dni", "find")
    # The input is immediately to the right of the "Find Customer By DNI" label.
    x, y = dni[0]
    click(driver, (x + 55, y))
    ActionChains(driver).send_keys("234").perform()
    click(driver, max(find))  # The Find button is to the right of the label.
    _, (_, deposit) = wait_for_words(driver, "234", "deposit")
    click(driver, deposit[0])

    screenshot, (balance,) = wait_for_words(driver, "balance")
    # Read the account and balance rows as one block, excluding the background window.
    x, y = balance[0]
    account_rows = Image.open(io.BytesIO(screenshot)).crop((x - 97, y - 41, x + 206, y + 15))
    text = read_pixels(account_rows, 3, "--psm", "6")
    if not re.search(r"\b\d+\s*EUR\b", text) or not re.search(r"\bbalance\s+9000[.,]0\b", text):
        raise AssertionError(f"Expected a EUR account with balance 9000.0, saw {text!r}")
    (EVIDENCE / "teller-browser.png").write_bytes(screenshot)
    print("Browser check passed: selected Oil platform-Kiosk and LaRevar, found DNI 234, saw EUR 9000.0.")


if __name__ == "__main__":
    options = webdriver.ChromeOptions()
    for flag in ("--headless=new", "--no-sandbox", "--disable-dev-shm-usage", "--window-size=1600,1000"):
        options.add_argument(flag)
    with webdriver.Chrome(service=Service("/usr/bin/chromedriver"), options=options) as browser:
        try:
            test_teller(browser)
        except Exception:
            browser.save_screenshot(str(EVIDENCE / "teller-browser-failure.png"))
            raise
