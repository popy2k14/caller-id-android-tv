FROM python:3.13-alpine
RUN pip install --no-cache-dir cryptography==51.0.1
COPY server.py /server.py
CMD ["python3", "-u", "/server.py"]
