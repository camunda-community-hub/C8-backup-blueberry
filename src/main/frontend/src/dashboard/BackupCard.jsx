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
 * @param scheduler the section "scheduler" of /api/dashboard/all (next execution)
 */
function BackupCard({backup, scheduler}) {
    return (
        <Card>
            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Backup</Card.Header>
            <Card.Body>
                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                    <tbody>
                    <tr>
                        <td style={{verticalAlign: "middle"}}>Status</td>
                        <td style={{textAlign: "center"}}>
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
                            <td style={{textAlign: "right"}}>
                                {backup.latest.backupId}
                                <br/>
                                {renderStatusTag(backup.latest.status)}
                                {backup.latest.backupTime &&
                                    <><br/><span
                                        className="text-muted">{new Date(backup.latest.backupTime).toLocaleString()}</span></>}
                            </td>
                        </tr>}
                    <tr>
                        <td>Total number of backups</td>
                        <td style={{textAlign: "right"}}>{backup.backupsCount}</td>
                    </tr>
                    <tr>
                        <td>backup complete</td>
                        <td style={{textAlign: "right"}}>{backup.backupsComplete}</td>
                    </tr>
                    <tr>
                        <td>backup partial</td>
                        <td style={{textAlign: "right"}}>{backup.backupsPartial}</td>
                    </tr>
                    <tr>
                        <td>backup failed</td>
                        <td style={{textAlign: "right"}}>{backup.backupsFailed}</td>
                    </tr>
                    <tr>
                        <td>Next execution</td>
                        <td>
                            {scheduler.next}<br/>
                            in&nbsp;
                            {scheduler.delay}
                        </td>
                    </tr>
                    </tbody>
                </table>
            </Card.Body>
        </Card>
    );
}

export default BackupCard;
