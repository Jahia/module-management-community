import groovy.json.JsonOutput
import org.jahia.registries.ServicesRegistry

// The jobs that install the module updates on a schedule: their cron expressions, and the end and the error of their last run.
def scheduler = ServicesRegistry.getInstance().getSchedulerService().getScheduler()
def group = "UpdateModulesInBackground"
def jobs = scheduler.getJobNames(group).collect { name ->
    def data = scheduler.getJobDetail(name, group).getJobDataMap()
    [
        name : name,
        crons: scheduler.getTriggersOfJob(name, group).collect { it.getCronExpression() },
        ended: data.get("end")?.toString(),
        error: data.get("message")?.toString()
    ]
}
setResult(JsonOutput.toJson(jobs))
