package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.model.Measurement;
import com.pdipatria.sensibo.model.PublicWeatherStation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class ArpavWeatherStationProvider implements PublicWeatherStationProvider {
    private static final DateTimeFormatter ARPAV_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.ROOT);
    private static final ZoneOffset ARPAV_STANDARD_OFFSET = ZoneOffset.ofHours(1);
    private static final long STATION_INDEX_CACHE_MILLIS = java.time.Duration.ofHours(6).toMillis();

    private final URI xmlBaseUri;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private volatile List<PublicWeatherStation> cachedStations = List.of();
    private volatile long stationCacheExpiresAt;

    public ArpavWeatherStationProvider(
            @Value("${weather.arpav.xml-base-url:https://meteo.arpa.veneto.it/meteo/dati_meteo/xml/}") String baseUrl) {
        this.xmlBaseUri = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
    }

    @Override
    public String providerId() {
        return "ARPAV";
    }

    @Override
    public List<PublicWeatherStation> stations() {
        if (System.currentTimeMillis() < stationCacheExpiresAt && !cachedStations.isEmpty()) return cachedStations;
        synchronized (this) {
            if (System.currentTimeMillis() < stationCacheExpiresAt && !cachedStations.isEmpty()) return cachedStations;
            var parsed = parseStations(parseXml(fetch(xmlBaseUri.resolve("stazioni.xml"))));
            if (parsed.isEmpty()) throw new IllegalStateException("ARPAV station index contains no METEO stations");
            cachedStations = List.copyOf(parsed);
            stationCacheExpiresAt = System.currentTimeMillis() + STATION_INDEX_CACHE_MILLIS;
            return cachedStations;
        }
    }

    @Override
    public List<Measurement> observations(PublicWeatherStation station) {
        if (!providerId().equals(station.provider())) throw new IllegalArgumentException("Station belongs to another provider");
        Document document = parseXml(fetch(station.observationsUri()));
        String xmlStationId = text(document.getDocumentElement(), "IDSTAZ");
        if (!station.stationId().equals(xmlStationId)) {
            throw new IllegalStateException("ARPAV observation feed station ID does not match station index");
        }

        var measurements = new ArrayList<Measurement>();
        NodeList sensors = document.getElementsByTagName("SENSORE");
        for (int i = 0; i < sensors.getLength(); i++) {
            Node node = sensors.item(i);
            if (!(node instanceof Element sensor)) continue;
            String type = switch (text(sensor, "TYPE")) {
                case "TEMP" -> "TEMPERATURE";
                case "UMID" -> "HUMIDITY";
                default -> null;
            };
            if (type == null) continue;
            NodeList dataPoints = sensor.getElementsByTagName("DATI");
            for (int pointIndex = 0; pointIndex < dataPoints.getLength(); pointIndex++) {
                Node pointNode = dataPoints.item(pointIndex);
                if (!(pointNode instanceof Element point)) continue;
                String timestamp = point.getAttribute("ISTANTE");
                String rawValue = text(point, "VM");
                if (timestamp.isBlank() || rawValue.isBlank()) continue;
                try {
                    double value = Double.parseDouble(rawValue.trim().replace(',', '.'));
                    if (!Double.isFinite(value) || (type.equals("HUMIDITY") && (value < 0 || value > 100))
                            || (type.equals("TEMPERATURE") && (value < -80 || value > 70))) continue;
                    Instant measuredAt = LocalDateTime.parse(timestamp, ARPAV_TIME).toInstant(ARPAV_STANDARD_OFFSET);
                    measurements.add(new Measurement(type, measuredAt, value));
                } catch (RuntimeException ignored) {
                    // Feeds can contain missing or non-numeric sensor values; keep the remaining observations.
                }
            }
        }
        return List.copyOf(measurements);
    }

    private List<PublicWeatherStation> parseStations(Document document) {
        var stations = new ArrayList<PublicWeatherStation>();
        NodeList elements = document.getElementsByTagName("STAZIONE");
        for (int i = 0; i < elements.getLength(); i++) {
            Node node = elements.item(i);
            if (!(node instanceof Element station) || !"METEO".equalsIgnoreCase(text(station, "TIPOSTAZ"))) continue;
            String id = text(station, "IDSTAZ");
            String link = text(station, "LINKSTAZ");
            if (id.isBlank() || !link.matches("[0-9]+\\.xml")) continue;
            try {
                double longitude = Double.parseDouble(text(station, "X"));
                double latitude = Double.parseDouble(text(station, "Y"));
                if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
                        || !Double.isFinite(longitude) || longitude < -180 || longitude > 180) continue;
                URI observationsUri = xmlBaseUri.resolve(link);
                if (!xmlBaseUri.getHost().equalsIgnoreCase(observationsUri.getHost())) continue;
                stations.add(new PublicWeatherStation(providerId(), id, text(station, "NOME"), latitude,
                        longitude, observationsUri, 0));
            } catch (RuntimeException ignored) {
                // Ignore malformed station entries while retaining the rest of the public index.
            }
        }
        return stations;
    }

    private byte[] fetch(URI uri) {
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(java.time.Duration.ofSeconds(30))
                    .header("Accept", "application/xml, text/xml;q=0.9, */*;q=0.1")
                    .GET().build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) throw new IllegalStateException("ARPAV request failed (HTTP " + response.statusCode() + ")");
            return response.body();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("ARPAV request interrupted");
        } catch (IOException ex) {
            throw new IllegalStateException("ARPAV request failed due to a network error or timeout");
        }
    }

    private Document parseXml(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            try (var input = new ByteArrayInputStream(xml)) {
                return factory.newDocumentBuilder().parse(input);
            }
        } catch (Exception ex) {
            throw new IllegalStateException("ARPAV returned invalid XML");
        }
    }

    private static String text(Element element, String tagName) {
        NodeList nodes = element.getElementsByTagName(tagName);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().trim();
    }
}
