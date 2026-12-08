// -----------------------------------------------------------
//
// SchedulerCard
//
// The card "Scheduler" of the dashboard: the schedule of the backups of the cluster
//
// -----------------------------------------------------------

import React from 'react';
import {Card} from 'react-bootstrap';
import {renderStatusTag} from "./StatusTag";

/**
 * @param scheduler the section "scheduler" of /api/dashboard/all
 */
function SchedulerCard({scheduler}) {
    return (
        <Card>
            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Scheduler</Card.Header>
            <Card.Body>
                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                    <tbody>
                    <tr>
                        <td>Scheduler</td>
                        <td style={{textAlign: "center"}}>{renderStatusTag(scheduler.statusScheduler)}</td>
                    </tr>
                    <tr>
                        <td>Scheduler Cron</td>
                        <td>{scheduler.cron}</td>
                    </tr>
                    </tbody>
                </table>
            </Card.Body>
        </Card>
    );
}

export default SchedulerCard;
