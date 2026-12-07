// -----------------------------------------------------------
//
// BackupConfigurationCard
//
// The card "Configuration", shared by the Backup page and the Restore page: the backup mode, the scheduler, the retention period, the
// secondary storage and the vendor of its database, each with its origin (the cluster, or the configuration of Blueberry).
// After each parameter, the icon "command" opens a section with where the value was read (as in the page Configuration).
// The icon on the top right asks Blueberry to read the cluster again.
//
// The first line is the status of the configuration (the rules): CORRECT, FAILED, INPROGRESS...
//
// The prefixes of the indices of Elasticsearch: the secondary storage (only if it is Elasticsearch / OpenSearch), the Zeebe records and
// Optimize (only if Optimize is enabled).
//
// The answer of the API /api/backup/parameter:
//   { "backupmode": {"name": "Backup mode", "value": "CONTINUOUS", "origine": "ACTUATOR",
//                    "parameter": "CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS", "command": "actuator:CAMUNDA_..."},
//     "scheduler": {...}, "retention": {...}, "secondarystorage": {...}, "databasevendor": {...} }
//
// -----------------------------------------------------------

import React from 'react';
import {Button, Tag} from "carbon-components-react";
import {ArrowRepeat, Gear, Terminal} from "react-bootstrap-icons";
import {Card} from "react-bootstrap";

// the parameters of the card, in the order of the lines
const PARAMETERS = ["status", "backupmode", "scheduler", "retention", "secondarystorage", "databasevendor",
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
    return value ? <Tag type={value === "ACTUATOR" ? "green" : "gray"} size="sm">
        {value === "ACTUATOR" ? "cluster" : "config"}</Tag> : null;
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
                    <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                        <tbody>
                        {PARAMETERS.map((key) => this.renderRow(key))}
                        </tbody>
                    </table>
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
