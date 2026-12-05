FROM maven:3.9.11-eclipse-temurin-21 AS build

WORKDIR /app

COPY pom.xml .
RUN mvn dependency:go-offline

COPY src ./src

RUN mvn clean package -DskipTests


FROM eclipse-temurin:21-jre-jammy

# PaddleOCR runs in a dedicated Python environment inside the backend container.
RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 python3-venv libgomp1 libglib2.0-0 libgl1 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY ocr/requirements.txt ./ocr/requirements.txt
RUN python3 -m venv /opt/ocr-env \
    && /opt/ocr-env/bin/pip install --no-cache-dir -r ocr/requirements.txt

COPY ocr/paddle_vin_worker.py ./ocr/paddle_vin_worker.py
COPY --from=build /app/target/*.jar app.jar

ENV OCR_PYTHON=/opt/ocr-env/bin/python \
    OCR_SCRIPT=/app/ocr/paddle_vin_worker.py \
    PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK=1

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
