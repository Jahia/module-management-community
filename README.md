# Module Management Community

A community-driven module management extension for Jahia, providing GraphQL endpoints and UI integrations for managing
Jahia modules.

## Features

- GraphQL API for module management
- UI extension for Jahia administration with column filtering
- Integration with Maven for module metadata resolution
- Optional [scheduled updates](#scheduled-updates) of the Jahia modules

## Technologies

### Backend
- Java 11
- Maven
- GraphQL (graphql-java)
- OSGi Framework

### Frontend
- React 18
- Vite with @jahia/vite-federation-plugin (Module Federation, app-shell 4.1)
- Apollo Client 3
- @jahia/moonstone (Jahia design system)
- Mermaid (dependency visualization)
- react-i18next (internationalization)
- SCSS

## Getting Started

### Prerequisites

- Java 11
- Node.js v24.14.0
- Yarn 4 (`.yarn/releases`, through `yarnPath`)
- Maven 3.6+

### Requirements on the Jahia server

- Jahia 8.2.3.11 or later.
- app-shell 4.1 or later. The UI is a Vite build that registers in app-shell 4.1, and the module declares `app-shell=4.1` in `jahia-depends`.
- jcontent 3.7.0 or later. The UI uses Moonstone 2.20 components, such as `DataTable`, and the administration loads the Moonstone that jcontent ships: jcontent 3.7.0 is the first release with Moonstone 2.20. The module declares `jcontent=3.7.0` in `jahia-depends`, so Jahia does not start it on an older jcontent. Some Jahia 8.2 images ship an older jcontent: install a newer one first.

## How to deploy
Build the project using Maven:

```sh
mvn clean install
```
Deploy the built bundle to your Jahia instance via the module management UI.

### Deploy on Docker
Deploy the built bundle to your Jahia instance with Docker:

```sh
mvn clean install jahia:deploy -Djahia.deploy.targetContainerName="jahia"
```

## Usage

- Deploy the built module to your Jahia instance.
- Access the GraphQL API for module management operations.
- Use the UI extension in Jahia's administration interface at `/jahia/administration/module-management-community`.

## Column Filtering

The modules table provides interactive, client-side column filters that narrow down the list without a page reload.

### Module Name filter

A free-text input in the **Module name** column header filters rows by bundle symbolic name (case-insensitive, substring match).

```
┌─────────────────────────────┐
│ Module name ↑               │
│ [Filter by symbolic name…]  │
└─────────────────────────────┘
```

Typing `dashboard` will keep only rows whose symbolic name contains `dashboard`.

### Type filter

A dropdown in the **Type** column header filters rows by bundle type.

| Option | Behaviour |
|--------|-----------|
| **Jahia modules** *(default)* | Shows only Jahia module types: `module`, `system`, `templatesSet`. Plain OSGi bundles are hidden. |
| **All** | Shows every installed bundle regardless of type. |
| **module** | Shows only bundles of type `module`. |
| **system** | Shows only bundles of type `system`. |
| **bundle** | Shows only plain OSGi bundles. |
| **templatesSet** | Shows only bundles of type `templatesSet`. |

Changing the type filter resets the pagination back to page 1.

### Support column and filter

The store gives each module a support status: *Supported*, *Community*, *Labs*, *Pre-released* or *Legacy*. The **Support** column shows the status of each installed module, and its cell stays empty for a module that the store does not list, such as a custom module, or lists with no status.

The filter row then shows a **Support** chip. Its editor lists the statuses of the installed modules, then *No store status* for the modules whose cell is empty. Several checked statuses keep the modules of any of them, and no checked status keeps every module.

A sort on the **Support** column follows the order of the editor, and the modules with no store status come last in both directions.

The status comes from the store index that the module reads, `modules-repository.moduleList.json`. The column and the chip do not show while that index is empty, as while it loads after the module starts, nor when the module reads the bundled copy of the index, which holds no status. A processing server loads the index when the module starts. A browsing node of a cluster does not, so the column and the chip show there only once the index loads, as when someone opens the *Install from store* dialog on that node.

### Updates filter

When at least one update is available, the filter row shows an **Updates** chip. Its editor holds these checkboxes:

- *Show updates only* hides every module that has neither a direct update nor a dependent-module update available.
- *Major updates*, *Minor updates* and *Patch updates* keep the modules whose own update is of that kind. Several checked kinds keep the modules of any of them.

The clear button of the chip unchecks every box. The chip stays in the row while a box is checked, even when no update is left.

> **Note:** All the filters (name, type, state, support, updates-only, kind of update) are applied simultaneously, so only rows that satisfy every active filter are shown.

## Update summary

A line above the filters counts the installed modules with an update, and the updates of each kind. It also gives the time of the last check of the store.

The kind of an update comes from the first number that goes up, from the installed version to the available one. The first number gives a **major** update, the second a **minor** update, the third a **patch** update. A major update can break a site, so its chip in the **Available version** column has a warning color. An update whose numbers do not go up has no kind, as from `1.2.0-SNAPSHOT` to `1.2.0`. The summary counts it, and no kind filter keeps it.

Each kind in the summary is a button: it clears the other filters, checks every type, and shows the modules with that kind of update.

A server that checks no update shows no summary, because no check found that every module is up to date. That is the case of a browsing node of a cluster, and of a server in maintenance or read-only mode. It is also the case while the store index loads after the module starts.

## Scheduled updates

The module can install the available updates of the Jahia modules on a schedule. This is off by default. To turn it on, open the ⋮ menu of the Modules screen and choose **Scheduled updates…**. The dialog has two examples of schedules and a field for any other [Quartz cron expression](https://www.quartz-scheduler.org/documentation/quartz-1.8.6/tutorials/crontrigger.html). It shows the next three runs, in the time zone of the server, and refuses an expression that is not valid. A user needs the `admin` permission on the server to save.

The dialog saves the settings in `karaf/etc/org.jahia.support.modulemanagement.services.ModuleManagementCommunityService.cfg`, and keeps the comments and the other settings of the file. You can also edit the file:

```properties
# Every Sunday at 3 AM, in the time zone of the server
updateModulesInBackgroundCron = 0 0 3 ? * SUN
```

A change of the file applies at once, except in read-only mode, where Jahia refuses to change its jobs: save the file again, or restart, once that mode ends. An empty value turns the schedule off, and so does an invalid one, which the module logs at `ERROR`. In a cluster, only the processing server runs the job.

Each run reads the store index again, then updates the modules as `updateModules` does, and starts the new versions:

- It installs every kind of update, **major updates included**, which can break a site. List the modules that you update by hand in `excludedModules`: an entry excludes the module of that name, and the modules whose name starts with it and a dot. An entry that the module cannot read, such as `*jcontent`, is logged at `ERROR` and excludes nothing: no scheduled update runs, and `updateOnModuleStartup` prepares none, until you correct it. An update that waits for the next start of Jahia does not run either when, by then, `excludedModules` lists one of its modules or has an entry that the module cannot read, nor when one of its modules is not installed any more: the log gives the reason, none of its modules is updated, and the script stays in the folder `patches/provisioning` with the suffix `.failed`. An excluded module gets no scheduled security update either. The module list shows no update for it, but the **Version history** tab of its details still offers the newer versions of the store.
- When it finds more updates than `maxModulesToUpdate`, it installs none of them, and Jahia reports the job as failed. Install some by hand, or raise the limit.
- It installs nothing when the store does not answer, nor in maintenance or read-only mode.
- It leaves out an update when a dependency would be unmet, with the reason in the log.

### Security updates only

To install only the updates that fix known security issues, turn on **Security updates only** in the dialog, or set:

```properties
updateModulesInBackgroundSecurityOnly = true
```

The list of these issues comes from the module [security-updates](https://github.com/Jahia/security-updates), 1.3.0 or later, which this module does not require otherwise. It covers the Jahia security advisories, and the versions that the owner of a module flagged as security fixes on the store.

- The job installs the **lowest version that fixes** every known issue of a module, not the latest version.
- It leaves a module as it is, with the reason in the log, when that version cannot be installed: the store does not offer it, it needs a later Jahia, a dependency would be unmet, `excludedModules` lists the module, or the module changed since the last check of `security-updates`. It tries no other version.
- A version that fixes the known issues can have an issue of its own: the next run after the next check of `security-updates` installs the fix for that one.
- It installs nothing at all, and never falls back to every update, when `security-updates` is missing, is stopped, or has no recent security report. The log gives the reason.
- `maxModulesToUpdate` counts the security updates alone.
- It applies only to the scheduled updates: `updateOnModuleStartup` still installs every update.

`security-updates` reads the security feed of the Jahia Store by default. Without recent data from it, or from a feed of your own, the job installs nothing.

`refreshModuleUpdatesInBackgroundCron` is another schedule: it only reads the store index, every day at 2 AM by default, and installs nothing. An empty value turns it off, and so does an invalid one, which the module logs at `ERROR`. `updateOnModuleStartup` installs the updates without the limit each time the module starts, and at each change of this file, a new schedule included. The dialog warns about it when it is on.

## GraphQL API

The module provides a comprehensive GraphQL API under `admin.modulesManagement` for querying and managing Jahia modules.

### Queries

**Core Queries:**
- **`installedModules(): [String]`**
  - Returns a list of all installed module symbolic names

- **`installedBundleTypes(): [String]`**
  - Returns lightweight pre-fetch data as `symbolicName:type` pairs for all bundles (improves UI performance for type filtering)

- **`storeStatuses(): [String]`**
  - Returns `symbolicName:status` pairs for the installed bundles that the store lists with a support status, such as `jcontent:supported`

- **`availableUpdates(filters: [String], force: Boolean = false): [String]`**
  - Returns modules that have updates available; optional regex filters to narrow scope
  - The server keeps the result of a check for two hours. With `force: true`, it reads the store index again and checks now, as the Refresh button of the page does

- **`lastUpdateTime(): String`**
  - Returns the timestamp when available updates were last checked

- **`maxModulesToUpdate(): Int`**
  - Returns the most modules that one `updateModules` call updates, the setting `maxModulesToUpdate`; 0 means no limit

- **`canForceUpdateAll(): Boolean`**
  - Returns true when the current user can pass `forceUpdateAll`: a super administrator, that is root or a member of the server group `administrators`

- **`scheduledUpdates(): ScheduledModuleUpdates`**
  - Returns the settings of the scheduled updates: `cron` (empty when no update is scheduled), `securityOnly`, `timeZone` (that of the server), `securityUpdatesRunning` (whether the module `security-updates` 1.3.0 or later runs) and `updateOnModuleStartup`

- **`schedulePreview(cron: String!): ModuleUpdateSchedulePreview`**
  - Checks a cron expression without saving it: `nextRuns` has its next three runs, and `error` says why it is refused

- **`clustered(): Boolean`**
  - Returns true if the Jahia instance is clustered (Karaf Cellar enabled)

- **`bundle(name: String, version: String): GqlBundle`**
  - Returns detailed information about a specific bundle (symbolicName, bundleId, state, version, dependencies, manifest, deployment status, cluster state, etc.)

- **`features(jahiaOnly: Boolean, filters: [String]): [GqlFeature]`**
  - Returns available Karaf features; `jahiaOnly` defaults to true to show Jahia modules only

- **`storeModules(searchTerm: String): [GqlAvailableStoreModule]`**
  - Returns compatible store modules not currently installed, filtered by search term and sorted by symbolic name

- **`exportYamlPreview(types: [String], embedAll: Boolean): String`**
  - Previews the YAML provisioning script that would be generated for a snapshot export without downloading the ZIP

### Mutations

**Module Updates:**
- **`updateModules(jahiaOnly: Boolean, dryRun: Boolean, autostart: Boolean, uninstallPrevious: Boolean, forceUpdateAll: Boolean, onStartup: Boolean, filters: [String]): GqlUpdateModulesResult`**
  - Updates modules; returns the updated modules, the provisioning YAML, in `skipped` each update left out of the YAML, and in `unchecked` each update in the YAML whose dependencies could not be checked, each with its reason
  - Before it writes the YAML, it reads the manifest of each new version from its `downloadUrl` and leaves out an update when a dependency would be unmet after the batch: a module that the new version requires, or a module that an active module requires from the previous version. An update whose manifest cannot be read goes into the YAML unchecked, and another update that requires its module is checked against the version it installs; when that version cannot be read, the other update goes into the YAML unchecked too
  - `jahiaOnly` (default: true) — updates only Jahia modules if true
  - `dryRun` (default: false) — previews changes without applying; above `maxModulesToUpdate`, a dry run still runs, for every user, and returns `limitWarning`: the real run will be refused unless the limit is raised or the update is forced
  - `autostart` (default: false) — automatically starts bundles after update
  - `uninstallPrevious` (default: false) — written to the YAML as `uninstallPreviousVersion`; Jahia removes the previous version of each updated module whatever this flag says, even when the new version does not start
  - `forceUpdateAll` (default: false) — updates more modules than `maxModulesToUpdate`; only a super administrator (root, or a member of the server group `administrators`) can pass it, another user gets an error. The Karaf command `jahia:module-community-update --force` follows the same rule for the user logged in through SSH, and refuses `--force` in a shell that does not give its user, such as a provisioning `karafCommand`
  - `onStartup` (default: false) — the option **Update on next startup** of the page: writes the YAML to `patches/provisioning` with the suffix `.skipped`, and runs it at the next start of the processing server, once the cluster is started when there is one. Each update that waits runs, the oldest first, except those that `excludedModules` or a removed module stops, as described above. In maintenance or read-only mode, they wait for the next start. The scripts that version 1.2.0 or older left in the folder do not run either, as they can be old: they get the suffix `.failed`, prepare the update again if you still need it
  - `filters` — regex patterns to filter by module name
  - Returns `limitWarning` (String) — set when a dry run found more modules to update than `maxModulesToUpdate`

**Scheduled Updates:**
- **`saveScheduledUpdates(cron: String!, securityOnly: Boolean!): ScheduledModuleUpdates`**
  - Saves the settings `updateModulesInBackgroundCron` and `updateModulesInBackgroundSecurityOnly`; an empty `cron` turns the schedule off. Answers an error for an expression that is not valid, and in read-only mode

**Per-Bundle Operations:**
- **`bundle(bundleId: Long)`** returns a mutation object with:
  - `start(): String` — starts the bundle
  - `stop(): String` — stops the bundle
  - `uninstall(): String` — uninstalls the bundle
  - `refresh(): String` — refreshes the bundle
  - `enableOnSites(siteKeys: [String]): String` — enables module on specified sites
  - `disableOnSites(siteKeys: [String]): String` — disables module on specified sites

**Installation & Import:**
- **`installBundleFromStore(symbolicName: String, version: String): String`**
  - Installs a specific version of a module from the Jahia store catalogue via server-side provisioning script

- **`installStoreModules(symbolicNames: [String]): String`**
  - Installs one or more store modules (latest compatible non-SNAPSHOT version) in a single provisioning execution

- **`installBundleFromJcr(jcrPath: String): String`**
  - Installs a bundle version from JCR (useful for rollback to previous versions stored in `/module-management/bundles/`) through the Jahia module manager, then removes the other installed versions. The mutation answers an error when the version cannot be installed

- **`importModule(bundleId: Long, force: Boolean): String`**
  - Imports a module from the file system into the OSGi framework

**Provisioning & Cleanup:**
- **`generateProvisioningScript(symbolicNames: [String]): String`**
  - Generates YAML provisioning script to replay given non-SNAPSHOT modules on another server

- **`cleanupJcrVersions(): String`**
  - Removes old module versions from JCR store, keeping only currently-installed and one previous version per module; returns summary

**Clustered Operations** (only when `clustered()` returns true):
- **`synchronizeBundles(): String`** — synchronizes bundles across cluster nodes
- **`pushBundles(): String`** — pushes bundle state to cluster
- **`pullBundles(): String`** — pulls bundle state from cluster

### Example Queries

```graphql
query {
  admin {
    modulesManagement {
      clustered
      installedModules
      availableUpdates(filters: ["jcontent"])
      lastUpdateTime
      bundle(name: "jcontent") {
        symbolicName
        bundleId
        state
        version
        dependencies
        dependenciesGraph
      }
    }
  }
}
```

```graphql
mutation {
  admin {
    modulesManagement {
      updateModules(
        jahiaOnly: false
        dryRun: true
        filters: ["jcontent", ".*dashboard.*"]
      ) {
        yamlScript
        modules
        skipped { module reason }
        unchecked { module reason }
      }
    }
  }
}
```

**Note:** Fields `dependenciesGraph` and `moduleDependenciesGraph` return JSON strings representing dependency relationships as Mermaid.js syntax.

## REST API

The module exposes three REST servlets for file-based operations:

- **POST `/module-management-community/upload`** — Upload and deploy JAR files or execute YAML provisioning scripts
- **GET `/module-management-community/export`** — Export module snapshots as ZIP with provisioning metadata
- **POST `/module-management-community/import`** — Import previously exported module snapshots

All REST endpoints are gated by the `provisioningAccess` permission (see Security below).

The upload installs a `.jar` module, or a `.tgz` JavaScript module package, through the Jahia module manager, as `installOrUpgradeBundle` does: it starts the module and removes its older versions. When the same release or a more recent version is installed, the answer says so and nothing is deployed. When the module cannot be installed, the answer is `500` `{"error":"Module deployment failed"}`. A `.yaml` file is run as a provisioning script.

The import accepts bundle installation entries only (`installBundle`, `installAndStartBundle`, `installOrUpgradeBundle`). It installs the bundles through the Jahia module manager, with the provisioning semantics of these entries: a bundle version that is already installed is skipped unless `forceUpdate` is set, and `installOrUpgradeBundle` skips a bundle when a more recent version is installed. The answer is `200` with the number of deployed and skipped bundles, or `500` `{"error":"Import failed"}` when the script is refused or a bundle cannot be installed. The server log gives the detail.

### Calling the export and import endpoints from a script

The API scope that grants `/export` and `/import` applies to requests whose `Origin` (or `Referer`) header names the Jahia host. A script that calls them with basic authentication must send this header, with the scheme, host and port of the request URL. Without it, the endpoints answer `401`.

A request signed in with the Jahia session cookie, as the admin UI sends it, is accepted when it carries the `X-Requested-With: XMLHttpRequest` header and an `Origin` (or `Referer`) header that names the Jahia host. Any other session request answers `401`.

```
curl -u admin -H 'Origin: https://jahia.example.com' -o snapshot.zip \
  'https://jahia.example.com/modules/module-management-community/export?types=templatesSet'
curl -u admin -H 'Origin: https://jahia.example.com' -F archive=@snapshot.zip \
  'https://jahia.example.com/modules/module-management-community/import'
```

## Security

Each surface of the module requires a permission on the root path `/`:

- **GraphQL mutations** (`admin.modulesManagement`): the **`admin`** permission, which the server administrator role carries.
- **GraphQL queries** (`admin.modulesManagement`): the **`graphqlAdminQuery`** permission.
- **REST endpoints:** the **`provisioningAccess`** permission, enforced through the OSGi authorization system, as `/src/main/resources/META-INF/configurations/org.jahia.bundles.api.authorization-modulemanagementcommunity.yml` declares.
- **Note:** These are high-privilege operations that allow bundle deployment, execution, and potential RCE. Grant carefully; typically only admins and DevOps teams should have access.

### Store module index egress policy

`storeModuleListUrl` (OSGi PID `org.jahia.support.modulemanagement.services.ModuleManagementCommunityService`)
is fetched by the Jahia JVM, which makes it a server-side request forgery sink. Because the component
declares `configurationPolicy = REQUIRE` with no `@Modified` method, any write to its `.cfg` makes
Felix SCR reactivate it — and activation schedules a store index refresh on its own. A configuration
write therefore turns straight into an outbound request, with no further admin action.

The value is vetted before every request, and again on every redirect hop:

| Rule | Rejected examples |
|------|-------------------|
| `https` scheme only | `http://…`, `file:///etc/passwd`, `ftp://…` |
| No credentials in the URL | `https://admin:secret@host/…` |
| Host must not resolve to a non-routable or internal address | `127.0.0.1`, `[::1]`, `0.0.0.0`, `169.254.169.254` (AWS/GCP/Azure metadata), `10/8`, `172.16/12`, `192.168/16`, `100.64/10` (incl. Alibaba metadata), `fd00::/8`, `fe80::/10`, multicast, `255/8` |
| IPv6 transition forms are judged by the IPv4 address they carry | `[::127.0.0.1]` (IPv4-compatible), `[::ffff:0:7f00:1]` (IPv4-translated), `[64:ff9b::7f00:1]` and `[64:ff9b:1::7f00:1]` (NAT64), `[2002:7f00:1::]` (6to4), `[2001:0:7f00:1::]` (Teredo) |
| Only RFC 3986 host syntax is accepted, so parser tricks fail closed | `127.1`, `0x7f.0.0.1`, `127.0.0.1.`, `https://evil.com\@169.254.169.254/`, `https://host;@169.254.169.254/` |
| All-digit host labels with a leading zero are refused | `0177.0.0.1` (this JVM reads decimal 177, an `inet_aton` proxy reads octal 127) |
| Host name not on the internal-name denylist | `localhost`, `metadata`, `metadata.google.internal`, `instance-data` |
| Redirects are not auto-followed | a 302 from an allowed host to `169.254.169.254` |

A rejected value is logged at `ERROR` and replaced by the shipped default; the module then serves the
catalogue bundled in the jar, so update detection degrades rather than failing. The same applies to a server
that has not reached the store since the module started: the page then shows the updates of the bundled catalogue,
which are as old as the module, and does not say so. The log does.

**Upgrade impact.** The policy is intentionally *not* configurable through OSGi — an allow-list stored
in the file an attacker can overwrite would defend nothing. If you point `storeModuleListUrl` at an
**internal mirror** (a private IP, a `localhost` proxy, or plain `http`), that configuration stops
working on upgrade: the module logs the rejection and falls back to the public store URL. Restore it
by setting the following on the Jahia JVM, which also permits plain `http`:

```
-Djahia.modulemanagement.storeIndex.allowInternalHosts=true
```

This property covers the catalogue alone. The mirror's module files must be served over `https`, from
a host listed in `jahia.modulemanagement.storeDownload.allowedHosts`, as
[Store download URLs](#store-download-urls) states.

Installations using the default `https://store.jahia.com/...` URL are unaffected and need no change.

A NAT64-wrapped **public** address (`64:ff9b::5db8:d822`) is still accepted, so an IPv6-only node
can keep reaching the legitimate store — only the embedded-internal variants are refused.

#### Known residual gaps

These are documented rather than closed. Each is a real limit of the control.

- **DNS rebinding.** The host is resolved by the validator and resolved again by the JVM when the
  socket opens, so a name answering differently between the two is not covered. Two things limit it
  in practice, both deployment-dependent: the JDK caches positive lookups for 30s by default, so
  unless `networkaddress.cache.ttl=0` both lookups hit one cache entry milliseconds apart; and
  because only `https` is admitted, a rebound internal host must still present a certificate valid
  for the attacker's name, leaving a blind TCP-connect probe rather than a readable response. With
  the escape hatch enabled, neither limit applies.
- **NAT64 network-specific prefixes.** The well-known `64:ff9b::/96` and local-use `64:ff9b:1::/48`
  are handled, but RFC 6052 also permits an operator-chosen prefix of any length. Those cannot be
  enumerated, so a node behind such a translator can still name an internal IPv4 in IPv6 form.
- **Forward proxies.** With `https.proxyHost` set, the hostname goes out in `CONNECT` and the proxy
  resolves it, so the address verdict no longer describes the destination.
- **The filter constrains *where*, not *what*.** An attacker who can rewrite the `.cfg` can still
  point the catalogue at their own *public* https host. What they can do with a catalogue they
  control is a separate concern from this control — see the `downloadUrl` handling in
  `updateModules`, which reads the manifest of each `downloadUrl` under this same policy, and applies
  unchecked an update whose manifest it refuses.
- **The escape hatch is not a hard boundary.** It is a system property, so an OSGi configuration
  write cannot set it, but it is read live and anything that can call `System.setProperty` (Karaf
  console, JMX, another bundle, a provisioning script) or edit `karaf/etc/system.properties` can.
  Those are root-equivalent on the node.

### Store download URLs

The module offers a version of the store catalogue only when its `downloadUrl` passes these rules:

- It uses `https`, on the host `store.jahia.com` or on a host that the JVM system property below names.
- Its path ends with the folder of the group, the module and that version, then the file:
  `…/<group path>/<name>/<version>/<file>` or `…/<group path>/<name>/<name>-<version>/<file>`. For the
  group `org.jahia.modules`, the group path is `org/jahia/modules`.
- On `store.jahia.com`, that folder is directly under `/modules/mavenproxy/store/` or
  `/files/live/sites/store/contents/modules-repository/`.
- It holds no query, no fragment, no percent-encoding, no quote and no control character.

An installed module gets only the versions that the catalogue lists under its own group, the
`Jahia-GroupId` of its manifest. A module that moved to another group in the store gets no update until
you install the version of the new group yourself.

When several groups list the name of a module that is not installed, the module offers the one of a
Jahia group, `org.jahia` or a group under it. If several Jahia groups list the name, it offers the last
one of the catalogue. If no Jahia group lists it, the name is not offered.

A version with no `downloadUrl` is not offered. A `downloadUrl` that starts with
`http://store.jahia.com/` moves to `https`, which the store also serves. A module whose name holds
other characters than letters, digits, `.`, `_`, `-` and spaces is not offered, nor a version that
does. The module logs the modules and versions it does not offer at `WARN`, once per catalogue
refresh.

A catalogue that serves its files from another host, such as an internal store, names that host on
the Jahia JVM. List several hosts with commas. When the download URLs write a port, even 443, add it
to the host:

```
-Djahia.modulemanagement.storeDownload.allowedHosts=store.example.com,mirror.example.com:8443
```

Like the property above, it is a system property, so the OSGi configuration of the module cannot set it.

**Upgrade impact.** Before this rule, the module installed a version with no `downloadUrl` from its
Maven coordinate. Three setups lose versions on upgrade:

- A catalogue whose versions have no `downloadUrl`: give each version the URL of its file.
- A mirror whose module files are on another host than `store.jahia.com`, or on plain `http`: serve
  them over `https`, and name that host in `jahia.modulemanagement.storeDownload.allowedHosts`.
- A mirror whose folders do not hold the group path: use the Maven layout.

Installations using the default `https://store.jahia.com/...` catalogue need no change.

## Contributing

Contributions are welcome! Please open issues or submit pull requests.

## License

This project is dual-licensed under:

1. **GNU General Public License v3 or later (GPL-3.0-or-later)** — for open-source use
2. **Jahia Solutions Enterprise License (JSEL)** — for commercial and enterprise deployments

See [LICENSE.txt](LICENSE.txt) and [pom.xml](pom.xml) headers for full licensing terms. For commercial licensing inquiries, contact sales@jahia.com.

## Maintainers

- [Jahia Community](https://github.com/Jahia/moduleManagementCommunity)
