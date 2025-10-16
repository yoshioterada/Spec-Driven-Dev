package com.skishop.platform.authentication.config;

import com.skishop.platform.authentication.config.provider.JwksProperties;
import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

@Configuration
public class JwksConfiguration {

    @Bean
    @Qualifier("jwksWebClient")
    public WebClient jwksWebClient(JwksProperties properties, WebClient.Builder builder) {
        return buildClient(properties, builder);
    }

    @Bean
    @Qualifier("openidMetadataWebClient")
    public WebClient openIdMetadataWebClient(JwksProperties properties, WebClient.Builder builder) {
        return buildClient(properties, builder);
    }

    private WebClient buildClient(JwksProperties properties, WebClient.Builder builder) {
        HttpClient httpClient = HttpClient.create()
                .responseTimeout(properties.readTimeout())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS,
                        Math.toIntExact(Math.min(Integer.MAX_VALUE, properties.connectTimeout().toMillis())));
        return builder.clone()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .build();
    }
}
