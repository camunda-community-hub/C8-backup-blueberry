// -----------------------------------------------------------
//
// BackupStatusTag
//
// The status of a backup as a Tag: the same wording and colors in the card "Backup" of the Backup page, in the list of backups
// and in the Scheduler page.
//
//   <BackupStatusTag status="COMPLETED"/>
//   <BackupStatusTag status={row.backupStatus} complete={row.complete}/>
//
// status:   PARTIALBACKUP, COMPLETED, INPROGRESS, FAILED, READY (anything else: shown as is, gray; empty: Unknown)
// complete: optional. false: the backup is partial
//
// -----------------------------------------------------------

import React from 'react';
import {Tag} from "carbon-components-react";

function BackupStatusTag({status, complete, style}) {
    if (status === "PARTIALBACKUP" || complete === false) {
        return <Tag type="red" style={style}>Partial</Tag>;
    }
    if (status === "COMPLETED" || complete === true) {
        return <Tag type="green" style={style}>Complete</Tag>;
    }
    if (status === "INPROGRESS") {
        return <Tag type="blue" style={style}>In progress</Tag>;
    }
    if (status === "FAILED") {
        return <Tag type="red" style={style}>Failed</Tag>;
    }
    if (status === "READY") {
        return <Tag type="green" style={style}>Ready</Tag>;
    }
    return <Tag type="gray" style={style}>{status || "Unknown"}</Tag>;
}

export default BackupStatusTag;
