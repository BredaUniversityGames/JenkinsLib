/**
 * Discord notification module.
 * Usage: discord.alert()
 *
 * Direct-use methods: discord.send(), discord.sendTestReport(), discord.sendCustom(), etc.
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.alert.Discord

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Discord(this)
    }
    return _impl
}

def alert(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'alert',
        name:     'Discord Alert',
        params:   impl.pipelineParams(overrides),
        alert:    { status, params, ctx -> impl.executeNotify(status, params, ctx) }
    )
}

// Direct-use methods
def send(Map buildInfo, String webhook) { getImpl().send(buildInfo, webhook) }
def sendTestReport(Map reportInfo, String webhook) { getImpl().sendTestReport(reportInfo, webhook) }
def sendReviewNotification(Map reviewInfo, String webhook) { getImpl().sendReviewNotification(reviewInfo, webhook) }
def sendCustom(String title, String messageColor, List fields, String webhook, Map footer = null, String content = null) {
    getImpl().sendCustom(title, messageColor, fields, webhook, footer, content)
}
def createGroup(String groupName, String groupDiscordID, groupSwarmID, String groupType, List groupsList) {
    getImpl().createGroup(groupName, groupDiscordID, groupSwarmID, groupType, groupsList)
}
def mentionGroup(String groupName, String groups) { return getImpl().mentionGroup(groupName, groups) }
def mentionGroups(List groupNames, String groups) { return getImpl().mentionGroups(groupNames, groups) }
def swarmIDtoDiscordID(String swarmID, String groups) { return getImpl().swarmIDtoDiscordID(swarmID, groups) }
