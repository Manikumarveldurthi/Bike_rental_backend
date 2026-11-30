package com.business.bikerental.payment;

import com.business.bikerental.common.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Minimal REST client (no SDK dependency). Only exercised with real credentials; unit tests use a fake RazorpayClient. */
@Component
public class RazorpayHttpClient implements RazorpayClient {
    private static final Logger log = LoggerFactory.getLogger(RazorpayHttpClient.class);
    private final RazorpayProperties props;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public RazorpayHttpClient(RazorpayProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    @Override
    public String createOrder(long amountPaise, String currency, String receipt) {
        try {
            String body = mapper.writeValueAsString(java.util.Map.of(
                    "amount", amountPaise, "currency", currency, "receipt", receipt, "payment_capture", 1));
            String auth = Base64.getEncoder().encodeToString((props.keyId() + ":" + props.keySecret()).getBytes(StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/orders"))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Basic " + auth)
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                log.error("Razorpay order creation failed: HTTP {}", res.statusCode());   // body not logged (may echo account data)
                throw new ApiException(HttpStatus.BAD_GATEWAY, "GATEWAY_ERROR", "Payment provider rejected the request");
            }
            return mapper.readTree(res.body()).path("id").asText();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("Razorpay call failed", e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "GATEWAY_UNAVAILABLE", "Payment provider unavailable. Please retry.");
        }
    }

    @Override
    public String createRefund(String razorpayPaymentId, long amountPaise, String receipt) {
        try {
            String body = mapper.writeValueAsString(java.util.Map.of("amount", amountPaise, "speed", "normal", "receipt", receipt));
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/payments/" + razorpayPaymentId + "/refund"))
                    .timeout(Duration.ofSeconds(15)).header("Authorization", basicAuth())
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                // The description (not the whole body) explains why, e.g. "refund amount greater than captured".
                String why = mapper.readTree(res.body()).path("error").path("description").asText("");
                log.error("Razorpay refund failed: HTTP {} {}", res.statusCode(), why);
                throw new ApiException(HttpStatus.BAD_GATEWAY, "GATEWAY_ERROR", why.isBlank() ? "Payment provider rejected the refund" : why);
            }
            return mapper.readTree(res.body()).path("id").asText();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("Razorpay refund call failed", e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "GATEWAY_UNAVAILABLE", "Payment provider unavailable");
        }
    }

    @Override
    public String findRefundIdByReceipt(String razorpayPaymentId, String receipt) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/payments/" + razorpayPaymentId + "/refunds?count=100"))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", basicAuth()).GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                log.error("Razorpay refund lookup failed: HTTP {}", res.statusCode());
                throw new ApiException(HttpStatus.BAD_GATEWAY, "GATEWAY_ERROR", "Could not check existing refunds");
            }
            for (var item : mapper.readTree(res.body()).path("items")) {
                if (receipt.equals(item.path("receipt").asText(null))) return item.path("id").asText();
            }
            return null;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("Razorpay refund lookup failed", e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "GATEWAY_UNAVAILABLE", "Payment provider unavailable");
        }
    }

    private String basicAuth() {
        return "Basic " + Base64.getEncoder().encodeToString((props.keyId() + ":" + props.keySecret()).getBytes(StandardCharsets.UTF_8));
    }
}
