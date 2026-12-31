package com.footyplanner.catalog.api;

import com.footyplanner.catalog.domain.Competition;

public record CompetitionResponse(
        String slug,
        String name,
        String shortName,
        String groupKey,
        boolean featured,
        TbcGuidanceResponse tbc,
        String logo) {

    public record TbcGuidanceResponse(int weeks, String text, boolean tv) {}

    public static CompetitionResponse from(Competition competition, CrestUrlResolver crestUrlResolver) {
        return new CompetitionResponse(
                competition.slug(),
                competition.name(),
                competition.shortName(),
                competition.groupKey(),
                competition.featured(),
                new TbcGuidanceResponse(competition.tbcWeeks(), competition.tbcText(), competition.tbcTv()),
                crestUrlResolver.resolve(competition.crestKey(), competition.espnLogoUrl()));
    }
}
