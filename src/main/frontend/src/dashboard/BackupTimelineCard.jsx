// -----------------------------------------------------------
//
// BackupTimelineCard
//
// The card "Backup timeline" of the dashboard: all the backups of the merged list, with the legend of the colors
//
// -----------------------------------------------------------

import React from 'react';
import {Tag} from "carbon-components-react";
import {Card} from 'react-bootstrap';
import BackupTimeline from "../component/BackupTimeline";

/**
 * All the backups for the time line. A server which does not send "timeline" yet (older version, not restarted)
 * sends only "history" (20 newest, label "ID 12"): use it.
 */
function getTimeline(backup) {
    if (!backup) {
        return [];
    }
    if (backup.timeline) {
        return backup.timeline;
    }
    return (backup.history || []).map((point) => ({
        backupId: parseInt(String(point.label).replace("ID ", ""), 10),
        status: point.status,
        backupTime: point.backupTime
    }));
}

/**
 * @param backup the section "backup" of /api/dashboard/all
 */
function BackupTimelineCard({backup}) {
    return (
        <Card>
            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Backup timeline</Card.Header>
            <Card.Body>
                {(!backup.history || backup.history.length === 0) &&
                    <p className="text-muted mb-2">
                        No backups in the merged list yet. Start a backup from the Backup tab, or
                        check component connectivity below if you expect existing backups.
                    </p>}
                <BackupTimeline timeline={getTimeline(backup)}/>
                <div style={{marginTop: "8px", fontSize: "0.85rem"}}>
                    <Tag type="green">Complete</Tag>{" "}
                    <Tag type="magenta">Partial</Tag>{" "}
                    <Tag type="blue">In progress</Tag>{" "}
                    <Tag type="red">Failed</Tag>{" "}
                    <Tag type="gray">Unknown</Tag>
                </div>
            </Card.Body>
        </Card>
    );
}

export default BackupTimelineCard;
