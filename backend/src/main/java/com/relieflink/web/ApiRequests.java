package com.relieflink.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ApiRequests {

    private ApiRequests() {
    }

    public record IncidentRequest(
            @NotBlank String incidentType,
            @NotBlank @Size(max = 100) String location,
            @NotBlank String severity,
            @Min(0) @Max(10_000) int people,
            @Size(max = 500) String description) {
    }

    public record SupplyRequest(
            @NotBlank String item,
            @Min(1) @Max(1_000) int quantity,
            @NotBlank @Size(max = 100) String location) {
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record PriorityRequest(@NotBlank String priority) {
    }

    public record TeamRequest(@NotBlank @Size(max = 64) String teamId) {
    }

    public record DecisionRequest(boolean approved) {
    }

    public record AvailabilityRequest(@NotBlank String availability) {
    }

    public record IncidentStatusRequest(@NotBlank String status) {
    }

    public record ReserveRequest(@NotBlank String requestId) {
    }

    public record BatchReserveRequest(@NotEmpty @Size(max = 100) List<@NotBlank String> requestIds) {
    }

    public record RestockRequest(
            @NotBlank String item,
            @Min(1) @Max(10_000) int quantity) {
    }

    public record SupplyStatusRequest(@NotBlank String status) {
    }
}
