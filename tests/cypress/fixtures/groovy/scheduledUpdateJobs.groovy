import groovy.json.JsonOutput
import org.jahia.registries.ServicesRegistry

// The jobs that install the module updates on a schedule: their cron expressions, and the error of their last run.
def scheduler = ServicesRegistry.getInstance().getSchedulerService().getScheduler()
def group = "UpdateModulesInBackground"
def jobs = scheduler.getJobNames(group).collect { name ->
    [
        name : name,
        crons: scheduler.getTriggersOfJob(name, group).collect { it.getCronExpression() },
        error: scheduler.getJobDetail(name, group).getJobDataMap().get("message")?.toString()
    ]
}
setResult(JsonOutput.toJson(jobs))
