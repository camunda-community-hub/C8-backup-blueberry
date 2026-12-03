// -----------------------------------------------------------
//
// StatusTag
//
// The tag of a status of the dashboard (connection, backup, scheduler)
//
// -----------------------------------------------------------

import React from 'react';
import {Tag} from "carbon-components-react";

export function renderStatusTag(status) {
    if (!status)
        return <Tag type="gray">Unknown</Tag>;
    switch (status) {
        case "READY":
            return <Tag type="green">Connected</Tag>;
        case "NOT_CONNECTED":
            return <Tag type="purple">Not connected</Tag>;
        case "CONNECTED":
            return <Tag type="green">Connected</Tag>;
        case "NO_IMPLEMENTATION":
            return <Tag type="gray">No implementation</Tag>;
        case "VERIFICATION_IN_PROGRESS":
            return <Tag type="blue">Verification in progress</Tag>;
        case "INPROGRESS":
            return <Tag type="blue">In progress</Tag>;
        case "PARTIALBACKUP":
            return <Tag type="magenta">Partial</Tag>;
        case "COMPLETED":
            return <Tag type="green">Complete</Tag>;
        case "FAILED":
            return <Tag type="red">Failed</Tag>;
        case "CORRECT":
            return <Tag type="green">Correct</Tag>;
        case "ACTIF":
            return <Tag type="green">Started</Tag>;
        case "INACTIF":
            return <Tag type="gray">Pause</Tag>;
        default:
            return <Tag type="gray">Unknown</Tag>;
    }
}
