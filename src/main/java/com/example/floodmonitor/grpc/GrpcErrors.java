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

    static RuntimeException invalidRequest(String description) {
        return new InvalidRequestException(description);
    }

    static StatusRuntimeException toStatus(RuntimeException error) {
        if (error instanceof InvalidRequestException) {
            return Status.INVALID_ARGUMENT.withDescription(error.getMessage()).asRuntimeException();
        }
        if (error instanceof StationNotFoundException) {
            return Status.NOT_FOUND.withDescription("Requested station or measurement not found").asRuntimeException();
        }
        LOGGER.error("Unexpected gRPC service failure", error);
        return Status.INTERNAL.withDescription("Unexpected server failure").asRuntimeException();
    }

    private static final class InvalidRequestException extends RuntimeException {

        private InvalidRequestException(String description) {
            super(description);
        }
    }
}
