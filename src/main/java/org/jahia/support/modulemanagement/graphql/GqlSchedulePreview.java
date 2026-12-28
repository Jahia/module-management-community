package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import org.jahia.support.modulemanagement.schedule.UpdateSchedule;

import java.time.Instant;
import java.util.List;

@GraphQLName("ModuleUpdateSchedulePreview")
@GraphQLDescription("What a cron expression gives, before it is saved")
public class GqlSchedulePreview {

    private static final int RUNS = 3;

    private final List<String> nextRuns;
    private final String error;

    private GqlSchedulePreview(List<String> nextRuns, String error) {
        this.nextRuns = nextRuns;
        this.error = error;
    }

    static GqlSchedulePreview of(String cron) {
        try {
            return new GqlSchedulePreview(UpdateSchedule.parse(cron).nextRuns(RUNS, Instant.now()), null);
        } catch (IllegalArgumentException e) {
            return new GqlSchedulePreview(List.of(), e.getMessage());
        }
    }

    @GraphQLField
    @GraphQLName("nextRuns")
    @GraphQLDescription("The next three runs, as ISO dates with the offset of the server; empty when the expression is refused")
    public List<String> getNextRuns() {
        return nextRuns;
    }

    @GraphQLField
    @GraphQLName("error")
    @GraphQLDescription("Why the expression is refused; null when it is valid")
    public String getError() {
        return error;
    }
}
