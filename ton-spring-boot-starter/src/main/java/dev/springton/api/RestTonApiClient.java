package dev.springton.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.springton.Network;
import dev.springton.TonPaymentProperties;
import dev.springton.address.TonAddress;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

public class RestTonApiClient implements TonApiClient {

    private final RestClient restClient;
    private final boolean testnet;

    public RestTonApiClient(TonPaymentProperties properties, ObjectMapper objectMapper) {
        this.testnet = properties.getNetwork() == Network.TESTNET;
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(properties.resolvedApiBaseUrl())
                .requestFactory(requestFactory)
                .defaultHeader("Accept", "application/json")
                .defaultHeader("User-Agent", "ton-spring-boot-starter");
        if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
            builder.defaultHeader("Authorization", "Bearer " + properties.getApiKey().trim());
        }
        if (objectMapper != null) {
            builder.messageConverters(converters -> {
                converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
            });
        }
        this.restClient = builder.build();
    }

    @Override
    public JsonNode getEvents(String accountId, Long afterLt, Long beforeLt, String sortOrder, int limit) {
        try {
            return restClient.get()
                    .uri(builder -> {
                        var uri = builder.path("/v2/accounts/{account}/events")
                                .queryParam("limit", limit)
                                .queryParam("subject_only", true)
                                .queryParam("sort_order", sortOrder);
                        if (afterLt != null) {
                            uri.queryParam("after_lt", afterLt);
                        }
                        if (beforeLt != null) {
                            uri.queryParam("before_lt", beforeLt);
                        }
                        return uri.build(accountId);
                    })
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new TonApiException("TonAPI events request failed with HTTP " + e.getStatusCode().value(), e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new TonApiException("TonAPI events request failed", e);
        }
    }

    @Override
    public Optional<TonAddress> resolveJettonWallet(TonAddress jettonMaster, TonAddress owner) {
        String master = jettonMaster.toFriendly(true, testnet);
        String ownerAddress = owner.toFriendly(false, testnet);
        try {
            JsonNode body = restClient.get()
                    .uri(builder -> builder
                            .path("/v2/blockchain/accounts/{master}/methods/get_wallet_address")
                            .queryParam("args", ownerAddress)
                            .build(master))
                    .retrieve()
                    .body(JsonNode.class);
            if (body == null || !body.path("success").asBoolean(false)) {
                return Optional.empty();
            }
            JsonNode address = body.path("decoded").path("jetton_wallet_address");
            if (!address.isTextual() || address.asText().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(TonAddress.parse(address.asText()));
        } catch (RestClientResponseException e) {
            throw new TonApiException("TonAPI get_wallet_address failed with HTTP " + e.getStatusCode().value(), e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new TonApiException("TonAPI get_wallet_address failed", e);
        }
    }
}
