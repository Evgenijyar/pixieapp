package ru.pixie.cabinet.security;

public record CabinetPrincipal(
        long userId,
        long workspaceId,
        long companyId,
        String displayName,
        String telegramUsername
) {}
