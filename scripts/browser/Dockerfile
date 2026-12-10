FROM debian:bookworm-slim

# Chromium, its driver, and Selenium come from the same Debian repository.
RUN apt-get update && apt-get install -y --no-install-recommends \
      chromium chromium-driver fonts-liberation python3-pil python3-selenium \
      tesseract-ocr tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*

COPY teller.py /opt/teller.py
ENTRYPOINT ["python3", "-u", "/opt/teller.py"]
