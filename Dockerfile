# Java 17
FROM eclipse-temurin:17-jdk

WORKDIR /app

# Copiar el archivo jar generado
COPY target/knote-1.0.0.jar app.jar

EXPOSE 8080

ENV MINIO_ACCESS_KEY=mykey
ENV MINIO_SECRET_KEY=mysecret

ENTRYPOINT ["java", "-jar", "app.jar"]