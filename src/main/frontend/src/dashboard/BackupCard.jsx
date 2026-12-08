// -----------------------------------------------------------
//
// BackupCard
//
// The card "Backup" of the dashboard: the status, the latest backup and the counters
//
// -----------------------------------------------------------

import React from 'react';
import {Tag} from "carbon-components-react";
import {Card} from 'react-bootstrap';
import {renderStatusTag} from "./StatusTag";

/**
 * @param backup    the section "backup" of /api/dashboard/all
 */
function BackupCard({backup}) {
    return (
        <Card>
            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Backup</Card.Header>
            <Card.Body>
                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                    <tbody>
                    <tr>
                        <td style={{verticalAlign: "middle"}}>Status</td>
                        <td>
                            {backup.statusBackup === "READY"
                                ? <Tag type="green">Processing</Tag>
                                : backup.statusBackup === "RECOVERY"
                                    ? <Tag type="purple">Recovery mode</Tag>
                                    : renderStatusTag(backup.statusBackup)}
                            <br/>
                            {backup.step}
                        </td>
                    </tr>
                    {backup.latest?.present &&
                        <tr>
                            <td>Latest backup</td>
                            <td>
                                {backup.latest.backupId}{" "}
                                {renderStatusTag(backup.latest.status)}
                                {backup.latest.backupTime &&
                                    <><br/><span
                                        className="text-muted">{new Date(backup.latest.backupTime).toLocaleString()}</span></>}
                            </td>
                        </tr>}
                    <tr>
                        <td>Total number of backups</td>
                        <td>{backup.backupsCount}</td>
                    </tr>
                    <tr>
                        <td>backup complete</td>
                        <td>{backup.backupsComplete}</td>
                    </tr>
                    <tr>
                        <td>backup partial</td>
                        <td>{backup.backupsPartial}</td>
                    </tr>
                    <tr>
                        <td>backup failed</td>
                        <td>{backup.backupsFailed}</td>
                    </tr>
                    </tbody>
                </table>
            </Card.Body>
        </Card>
    );
}

export default BackupCard;
