"""Submit operations through noVNC, then independently read the saved accounts."""

import csv
import io
import json
import re
import subprocess
import time
from pathlib import Path
from decimal import Decimal
from urllib.parse import urlencode
from urllib.error import HTTPError
from urllib.request import urlopen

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


def button(driver, pattern):
    _, (positions,) = wait_for_words(driver, pattern)
    click(driver, min(positions, key=lambda p: p[1]))


def keys(driver, *values):
    ActionChains(driver).send_keys(*values).perform()


def lookup(driver, value):
    _, (dni, find) = wait_for_words(driver, "dni", "find")
    x, y = dni[0]
    click(driver, (x + 55, y))
    ActionChains(driver).key_down(Keys.CONTROL).send_keys("a").key_up(Keys.CONTROL).perform()
    keys(driver, value)
    click(driver, max(find))


def saved(dni, *balances):
    url = "http://127.0.0.1:8080/teller/customers?" + urlencode({"dni": dni})
    expected = [("EUR", Decimal(amount)) for amount in balances]
    deadline = time.monotonic() + 8
    actual = None
    while time.monotonic() < deadline:
        try:
            with urlopen(url, timeout=5) as response:
                customer = json.load(response, parse_float=Decimal)
            accounts = sorted(customer["accounts"], key=lambda a: a["id"])
            actual = [(a["currency"], a["balance"]) for a in accounts]
            if customer["dni"] == dni and actual == expected:
                return
        except HTTPError as error:
            if error.code != 404:
                raise
        time.sleep(0.2)
    raise AssertionError(f"Saved balances for {dni}: expected {expected}, found {actual}")


def balance_screen(driver, expected):
    _, (balance,) = wait_for_words(driver, "balance")
    x, y = balance[0]
    deadline = time.monotonic() + 10
    while time.monotonic() < deadline:
        screenshot = driver.get_screenshot_as_png()
        rows = Image.open(io.BytesIO(screenshot)).crop((x - 40, y - 45, x + 250, y + 18))
        text = read_pixels(rows, 3, "--psm", "6")
        amounts = re.findall(r"(?<![\d.])\d+[.,]\d+\b", text)
        if re.search(r"EUR\b", text, re.I) and any(
                Decimal(a.replace(",", ".")) == Decimal(expected) for a in amounts):
            return screenshot
        time.sleep(0.2)
    raise AssertionError(f"Expected visible EUR balance {expected}, saw {text!r}")


def quote_screen(driver, total):
    _, (rate,) = wait_for_words(driver, "rate")
    x, y = rate[0]
    deadline = time.monotonic() + 10
    while time.monotonic() < deadline:
        screenshot = driver.get_screenshot_as_png()
        rows = Image.open(io.BytesIO(screenshot)).crop((x - 24, y - 14, x + 335, y + 67))
        quote = read_pixels(rows, 3, "--psm", "6")
        if all(value in quote for value in ("0.88", "0.09", total)):
            return screenshot
        time.sleep(0.2)
    raise AssertionError(f"Expected the GBP quote with EUR total {total}, saw {quote!r}")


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

    lookup(driver, "234")
    _, (_, deposit) = wait_for_words(driver, "234", "deposit")
    click(driver, deposit[0])

    (EVIDENCE / "teller-browser.png").write_bytes(balance_screen(driver, "9000.00"))
    print("Seeded customer 234 and EUR 9000 verified.", flush=True)
    ActionChains(driver).key_down(Keys.ALT).send_keys(Keys.F4).key_up(Keys.ALT).perform()

    customer_dni = str(time.time_ns())[-9:]
    button(driver, "add")
    wait_for_words(driver, "register", "opening")
    keys(driver, "Browser customer", Keys.TAB, customer_dni, Keys.TAB, "1000", Keys.TAB, Keys.SPACE)
    wait_for_words(driver, "registered")
    saved(customer_dni, "1000")
    lookup(driver, customer_dni)
    button(driver, "open")
    wait_for_words(driver, "opening")
    keys(driver, "1100", Keys.TAB, Keys.SPACE)
    wait_for_words(driver, "opened")
    saved(customer_dni, "1000", "1100")

    for action, amount, balance in (("deposit", "12.34", "1012.34"), ("withdraw", "2.34", "1010.00")):
        button(driver, action)
        wait_for_words(driver, "amount", "balance")
        # Account selector is first in keyboard order on opening the modal.
        keys(driver, Keys.TAB, amount, Keys.TAB, Keys.SPACE)
        balance_screen(driver, balance)
        saved(customer_dni, balance, "1100")
        keys(driver, Keys.ESCAPE)

    for sell, total, balance in ((False, "8.89", "1001.11"), (True, "8.71", "1009.82")):
        button(driver, "exchange")
        _, (quantity, buy) = wait_for_words(driver, "quantity", "buy")
        if sell:
            x, y = buy[0]
            click(driver, (x, y))
            click(driver, (x, y + 54))  # Sell is the second row in the JavaFX popup.
        x, y = quantity[0]
        click(driver, (x + 180, y))
        keys(driver, "10", Keys.TAB, Keys.SPACE)
        screenshot = quote_screen(driver, total)
        (EVIDENCE / ("teller-sell.png" if sell else "teller-buy.png")).write_bytes(screenshot)
        keys(driver, Keys.TAB, Keys.SPACE)  # Confirm the visible quote.
        balance_screen(driver, balance)
        saved(customer_dni, balance, "1100")
        keys(driver, Keys.ESCAPE)
    lookup(driver, customer_dni)
    button(driver, "deposit")
    (EVIDENCE / "teller-workflows.png").write_bytes(balance_screen(driver, "1009.82"))
    keys(driver, Keys.ESCAPE)
    history, _ = wait_for_words(driver, "transactions", "purchase", "withdrawal")
    (EVIDENCE / "teller-history.png").write_bytes(history)
    print("Browser journey passed: registered and found customer, opened two EUR accounts, "
          "posted deposit and withdrawal, bought and sold GBP, and reopened the final balance.")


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
