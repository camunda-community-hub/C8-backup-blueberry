// -----------------------------------------------------------
//
// PurgeSchedulerInfo
//
// The content of the card "Purge scheduler" (Scheduler page) and "Scheduler purge" (Purge page): the data of the purge scheduler returned by
// GET blueberry/api/scheduler/status (purge). The messages of the scheduler are displayed only when showMessages is true.
//
// -----------------------------------------------------------

import React from "react";
import {Terminal} from "react-bootstrap-icons";
import {origin} from "./BackupConfigurationCard";

function Line({label, value, parameter}) {
    const [open, setOpen] = React.useState(false);
    return (
        <div className="row" style={{marginBottom: "6px"}}>
            <div className="col-md-5"><b>{label}</b></div>
            <div className="col-md-7">
                {value === null || value === undefined || value === "" ? "-" : value}
                {parameter && <span style={{marginLeft: "8px", cursor: "pointer"}} title="Show the parameter" onClick={() => setOpen(!open)}>
                    <Terminal/>
                </span>}
                {parameter && open &&
                    <pre style={{background: "rgb(244, 244, 244)", border: "1px solid rgb(208, 208, 208)", borderRadius: "4px", padding: "10px", margin: "6px 0 0 0", fontSize: "0.85rem", whiteSpace: "pre-wrap"}}><code>{parameter}</code></pre>}
            </div>
        </div>
    );
}

function statusBadge(status) {
    const color = status === "disabled" ? "secondary" : (status === "in progress" ? "warning" : "success");
    return <span className={"badge bg-" + color}>{status}</span>;
}

function messageTable(rows) {
    if (!rows || rows.length === 0) {
        return <div className="text-muted" style={{marginTop: "10px"}}>No message during the last 24 hours</div>;
    }
    return (
        <table className="table table-sm" style={{marginTop: "10px", fontSize: "0.85rem"}}>
            <thead>
            <tr>
                <th style={{whiteSpace: "nowrap"}}>Time</th>
                <th>Message</th>
            </tr>
            </thead>
            <tbody>
            {rows.map((row, index) => (
                <tr key={index}>
                    <td style={{whiteSpace: "nowrap"}}>{row.time}</td>
                    <td>{row.message}</td>
                </tr>
            ))}
            </tbody>
        </table>
    );
}

export default function PurgeSchedulerInfo({purge, showMessages}) {
    if (!purge) {
        return <div className="text-muted">Loading...</div>;
    }
    const cluster = purge.cluster && purge.cluster.retention;
    return (
        <div>
            <Line label="Scheduler" value={statusBadge(purge.status)} parameter={purge.configuration.status}/>
            <Line label="Scheduler retention period" value={purge.retention} parameter={purge.configuration.retention}/>
            <Line label="Keep partial backup consistent" value={purge.keepPartialBackupConsistent ? "true" : "false"}
                  parameter={purge.configuration.keepPartialBackupConsistent}/>
            <Line label="Oldest backup" value={purge.oldestBackupTime ? purge.oldestBackupTime + " (backup " + purge.oldestBackupId + ")" : ""}
                  parameter={purge.configuration.oldestBackup}/>
            <hr style={{border: 0, borderTop: "6px solid #e0e0e0", width: "100%", margin: "12px 0"}}/>
            {cluster && <Line label={cluster.name} value={cluster.value ? <span><strong>{String(cluster.value)}</strong> {origin(cluster.origine)}</span> : ""}
                              parameter={cluster.command}/>}
            {showMessages && messageTable(purge.lastExecutionMessage)}
        </div>
    );
}
