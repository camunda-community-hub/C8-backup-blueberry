// -----------------------------------------------------------
//
// BackupConfigurationCard
//
// The card "Configuration", shared by the Backup page and the Restore page: the backup mode, the scheduler, the checkpoint, the retention period, the
// secondary storage and the vendor of its database, each with its origin (the cluster, or the configuration of Blueberry).
// After each parameter, the icon "command" opens a section with where the value was read (as in the page Configuration).
// The icon on the top right asks Blueberry to read the cluster again.
//
// The first line is the status of the configuration (the rules): CORRECT, FAILED, INPROGRESS...
//
// The prefixes of the indices of Elasticsearch: the secondary storage (only if it is Elasticsearch / OpenSearch), the Zeebe records and
// Optimize (only if Optimize is enabled).
//
// After a separator, where the backups are stored: the container of the cluster, the secondary storage with its snapshot repository (Elasticsearch)
// or its database (rdbms) and the container of its dump, then Optimize and the repositories of the Zeebe records and of Optimize.
//
// The answer of the API /api/backup/parameter:
//   { "backupmode": {"name": "Backup mode", "value": "CONTINUOUS", "origine": "ACTUATOR",
//                    "parameter": "CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS", "command": "actuator:CAMUNDA_..."},
//     "scheduler": {...}, "checkpoint": {...}, "retention": {...}, "secondarystorage": {...}, "databasevendor": {...} }
//
// -----------------------------------------------------------

import React from 'react';
import {Button, Tag} from "carbon-components-react";
import {ArrowRepeat, Gear, Terminal} from "react-bootstrap-icons";
import {Card} from "react-bootstrap";

// the parameters of the card, in the order of the lines
const PARAMETERS = ["status", "backupmode", "scheduler", "checkpoint", "retention",
    "secondaryprefix", "optimize", "zeeberecordprefix", "optimizeprefix"];

// The status of the configuration (the result of the rules)
function statusTag(value) {
    switch (value) {
        case "CORRECT":
            return <Tag type="green">Correct</Tag>;
        case "FAILED":
            return <Tag type="red">Failed</Tag>;
        case "INPROGRESS":
            return <Tag type="blue">In progress</Tag>;
        case "DEACTIVATED":
            return <Tag type="gray">Deactivated</Tag>;
        default:
            return <Tag type="gray">{value || "Unknown"}</Tag>;
    }
}

export function origin(value) {
    if (!value) {
        return null;
    }
    // ELASTICSEARCH: the value is read in Elasticsearch itself (the type of a snapshot repository)
    const label = value === "ACTUATOR" ? "cluster" : (value === "ELASTICSEARCH" ? "elasticsearch" : "config");
    return <Tag type={value === "ACTUATOR" ? "green" : (value === "ELASTICSEARCH" ? "blue" : "purple")} size="sm">{label}</Tag>;
}

/**
 * The value of a parameter of the configuration
 *
 * @param config the answer of the API
 * @param key    backupmode, scheduler, retention, secondarystorage or databasevendor
 * @return the value, an empty string when the parameter is not there
 */
export function configValue(config, key) {
    const entry = config ? config[key] : null;
    return entry && entry.value != null ? String(entry.value) : "";
}

class BackupConfigurationCard extends React.Component {

    constructor(props) {
        super(props);
        // the parameters which show their command
        this.state = {openCommands: {}};
    }

    /* Open or close the section showing the command of a parameter */
    toggleCommand(key) {
        const openCommands = {...this.state.openCommands};
        openCommands[key] = !openCommands[key];
        this.setState({openCommands: openCommands});
    }

    renderRow(key) {
        const entry = (this.props.config && this.props.config[key]) || {};
        const value = entry.value != null ? String(entry.value) : "";
        const open = this.state.openCommands[key] === true;
        return (
            <tr key={key}>
                <td style={{verticalAlign: "top"}}>{entry.name || key}</td>
                <td>
                    {key === "status" ? statusTag(value)
                        : value ? <strong>{value}</strong>
                        : (key === "backupmode" || key === "secondarystorage" ? "—"
                            // a prefix which is known, and empty
                            : (entry.origine && key.endsWith("prefix") ? <span className="text-muted">(none)</span> : ""))} {origin(entry.origine)}
                    &nbsp;
                    {entry.command &&
                        <span className="d-inline-block"
                              role="button"
                              title="Show / hide the command"
                              style={{cursor: "pointer"}}
                              onClick={() => this.toggleCommand(key)}>
                            <Terminal size={20} className={open ? "text-primary" : "text-muted"}/>
                        </span>}
                    {entry.command && open &&
                        <div style={{marginTop: "4px"}}>
                            <div className="text-muted" style={{fontSize: "0.8rem"}}>Parameter</div>
                            <pre style={{
                                background: "#f4f4f4",
                                border: "1px solid #d0d0d0",
                                borderRadius: "4px",
                                padding: "10px",
                                margin: 0,
                                fontSize: "0.85rem",
                                whiteSpace: "pre-wrap"
                            }}><code>{entry.command}</code></pre>
                        </div>}
                </td>
            </tr>
        );
    }

    /**
     * A value of the table "where the backups are stored": the text, the origin and the icon of the command (which opens under the value)
     *
     * @param key  the key in the answer of the API; nothing is shown when the API does not give it
     * @param text the text to show in place of the value of the API
     */
    storageValue(key, text) {
        const entry = this.props.config && this.props.config[key];
        if (!entry || (entry.value == null || entry.value === "")) {
            return null;
        }
        const value = text != null ? text : String(entry.value);
        const open = this.state.openCommands[key] === true;
        return (
            <div key={key} style={{marginBottom: "4px"}}>
                <strong>{value}</strong> {origin(entry.origine)}
                &nbsp;
                {entry.command &&
                    <span className="d-inline-block" role="button" title="Show / hide the command" style={{cursor: "pointer"}}
                          onClick={() => this.toggleCommand(key)}>
                        <Terminal size={20} className={open ? "text-primary" : "text-muted"}/>
                    </span>}
                {entry.command && open &&
                    <pre style={{background: "#f4f4f4", border: "1px solid #d0d0d0", borderRadius: "4px", padding: "10px", margin: "4px 0 0 0", fontSize: "0.85rem", whiteSpace: "pre-wrap"}}>
                        <code>{entry.command}</code></pre>}
            </div>
        );
    }

    /**
     * The table "where the backups are stored": Orchestration, Secondary storage, Zeebe record, Optimize.
     * 1st column the component, 2nd the type, 3rd where the backup is saved. The lines of Zeebe record and Optimize stay when Optimize is not present, empty.
     */
    renderStorageTable() {
        const config = this.props.config;
        if (!config || !config.storageorchestration) {
            return null;
        }
        const cellStyle = {border: "1px solid #d0d0d0", padding: "8px", verticalAlign: "top", textAlign: "left"};
        const repository = (key) => {
            const entry = config[key];
            return entry && entry.value ? this.storageValue(key, "snapshot [" + entry.value + "]") : null;
        };
        const rdbms = config.storagedatabase;
        // the container of the dump: "gcs / bucket": the type, then the place on the next line
        const rdbmsContainer = config.storagedatabasecontainer;
        const parts = rdbmsContainer && rdbmsContainer.value ? String(rdbmsContainer.value).split(" / ") : [];

        const secondaryType = rdbms
            // 3 lines: the type, the vendor and the name of the database, each with its source
            ? <>{this.storageValue("secondarystorage")}{this.storageValue("databasevendor")}{this.storageValue("storagedatabasename")}</>
            : (config.storagerepository
                ? this.storageValue("storagerepository", "elasticsearch / snapshot [" + config.storagerepository.value + "]")
                : this.storageValue("storagesecondary"));
        const secondaryWhere = rdbms
            // the type of the container, then the place (bucket, name or path), each with its source
            ? <>{this.storageValue("storagedatabasecontainer", parts[0])}{this.storageValue("storagedatabaselocation")}</>
            : this.storageValue("storagerepositorycontainer");

        const rows = [
            ["Orchestration", this.storageValue("storageorchestration"), null],
            ["Secondary storage", secondaryType, secondaryWhere],
            ["Zeebe record", repository("storagezeeberecordrepository"),
                <>{this.storageValue("storagezeeberecordcontainer")}{this.storageValue("storagezeeberecordbasepath")}</>],
            ["Optimize", repository("storageoptimizerepository"),
                <>{this.storageValue("storageoptimizecontainer")}{this.storageValue("storageoptimizebasepath")}</>]
        ];
        return (
            <table style={{borderCollapse: "collapse", width: "100%", border: "1px solid #d0d0d0"}}>
                <thead>
                <tr style={{backgroundColor: "rgba(0,0,0,.03)"}}>
                    <th style={cellStyle}>Component</th>
                    <th style={cellStyle}>Parameter</th>
                    <th style={cellStyle}>Storage</th>
                </tr>
                </thead>
                <tbody>
                {rows.map(([label, type, where]) =>
                    <tr key={label}>
                        <td style={cellStyle}>{label}</td>
                        <td style={cellStyle}>{type}</td>
                        <td style={cellStyle}>{where}</td>
                    </tr>)}
                </tbody>
            </table>
        );
    }

    render() {
        return (
            <Card>
                <Card.Header className="d-flex justify-content-between align-items-center"
                             style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>
                    <span><Gear/> Configuration</span>
                    <Button className="btn btn-sm btn-outline-secondary" title="Reload the configuration from the cluster"
                            aria-label="Refresh the configuration"
                            onClick={this.props.onRefresh}>
                        <ArrowRepeat/>
                    </Button>
                </Card.Header>
                <Card.Body>
                    <table style={{borderCollapse: "separate", borderSpacing: "10px", width: "100%"}}>
                        <tbody>
                        {PARAMETERS.map((key) => this.renderRow(key))}
                        </tbody>
                    </table>
                    {this.renderStorageTable()}
                </Card.Body>
            </Card>
        );
    }
}

/**
 * @param config    the answer of /api/backup/parameter
 * @param onRefresh called when the user clicks the refresh icon
 */
export function renderBackupConfigurationCard(config, onRefresh) {
    return <BackupConfigurationCard config={config} onRefresh={onRefresh}/>;
}

export default BackupConfigurationCard;
