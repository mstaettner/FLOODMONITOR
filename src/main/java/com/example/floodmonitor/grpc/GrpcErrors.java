package com.example.floodmonitor.grpc;

import com.example.floodmonitor.exception.StationNotFoundException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class GrpcErrors {

    private static final Logger LOGGER = LoggerFactory.getLogger(GrpcErrors.class);

    private GrpcErrors() {
    }

    static StatusRuntimeException toStatus(RuntimeException error) {
        if (error instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT.withDescription(error.getMessage()).asRuntimeException();
        }
        if (error instanceof StationNotFoundException) {
            return Status.NOT_FOUND.withDescription("Requested station or measurement not found").asRuntimeException();
        }
        LOGGER.error("Unexpected gRPC service failure", error);
        return Status.INTERNAL.withDescription("Unexpected server failure").asRuntimeException();
    }
}
