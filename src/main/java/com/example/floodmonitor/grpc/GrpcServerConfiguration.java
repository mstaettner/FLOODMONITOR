package com.example.floodmonitor.grpc;

import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.InetSocketAddress;

@Configuration
class GrpcServerConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdownNow")
    Server floodMonitorGrpcServer(FloodMonitorGrpcService service,
                                  @Value("${grpc.host:127.0.0.1}") String host,
                                  @Value("${grpc.port:9090}") int port) {
        return NettyServerBuilder.forAddress(new InetSocketAddress(host, port))
                .addService(service)
                .build();
    }
}
