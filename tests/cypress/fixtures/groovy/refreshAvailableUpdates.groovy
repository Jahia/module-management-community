import org.jahia.osgi.FrameworkService
import org.slf4j.LoggerFactory

// Checks the updates again against the store, past the cache of two hours, as a refresh after an install would.
def context = FrameworkService.getBundleContext()
def reference = context.getServiceReference("org.jahia.support.modulemanagement.ModuleManagementCommunityService")
def service = context.getService(reference)
try {
    LoggerFactory.getLogger("refreshAvailableUpdates").info("Available updates: {}", service.listAvailableUpdates(true, null, true))
} finally {
    context.ungetService(reference)
}
