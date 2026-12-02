import React from "react";
import {CheckCircleFill, HourglassSplit, XCircleFill} from "react-bootstrap-icons";

/**
 * Class of the alert according to the type of the message
 */
function alertClass(type) {
    switch (type) {
        case "ERROR":
            return "alert-danger";
        case "WARNING":
            return "alert-warning";
        default:
            return "alert-info";
    }
}

/**
 * The lines of a message: the list "content" of the API (one line each), else the single "message" of the older API
 */
function messageLines(entry) {
    if (Array.isArray(entry.content)) {
        return entry.content;
    }
    return entry.message ? [entry.message] : [];
}

/**
 * Renders operation log entries: one box per message, in the order received. The color follows the type (INFO, WARNING, ERROR).
 * In a box:
 *  - on the top: the status (normal), the name of the step (bold), and on the right the advancement (step/total, for example 1/8)
 *  - second line, when the message has a documentationLink: a link to the documentation
 *  - next line: the date (italic)
 *  - then one line per content
 *
 * @param messages   the messages of the API
 * @param totalSteps the total number of steps of the operation (the field totalSteps of the API)
 */
export function renderOperationLogMessages(messages, totalSteps) {
    if (!messages || messages.length === 0) {
        return null;
    }

    return (
        <div>
            {messages.map((entry, index) => (
                <div key={index}
                     className={`alert ${alertClass(entry.type)}`}
                     role="alert">
                    <div className="d-flex justify-content-between">
                        <span>
                            {entry.type}
                            {entry.component ? ` (${entry.component})` : ""}
                            {entry.stepName ? <> <strong>{entry.stepName}</strong></> : null}
                        </span>
                        {totalSteps > 0 && entry.step != null ? <span>{entry.step}/{totalSteps}</span> : null}
                    </div>
                    {entry.documentationLink ? (
                        <div>
                            <a href={entry.documentationLink} target="_blank" rel="noreferrer">Documentation</a>
                        </div>
                    ) : null}
                    {entry.date ? <div><em>{new Date(entry.date).toLocaleString()}</em></div> : null}
                    {messageLines(entry).map((line, lineIndex) => (
                        <div key={lineIndex}>{line}</div>
                    ))}
                </div>
            ))}
        </div>
    );
}

/**
 * Start of a step: the date of its first message, null if there is none
 */
function stepStart(stepMessages) {
    const times = stepMessages.filter((m) => m.date).map((m) => new Date(m.date).getTime()).filter((t) => !Number.isNaN(t));
    return times.length === 0 ? null : new Date(Math.min(...times));
}

/**
 * Duration of a step: from its first message to the first message of the next step that started. Null when the step has not started or
 * no later step started yet
 */
function stepDuration(step, all) {
    const start = stepStart(all.filter((m) => m.step === step.number));
    if (!start) {
        return null;
    }
    const nextStarts = all.filter((m) => m.step > step.number).map((m) => stepStart([m])).filter((d) => d);
    if (nextStarts.length === 0) {
        return null;
    }
    // the first message of the next step that has a message
    const nextStep = Math.min(...all.filter((m) => m.step > step.number).map((m) => m.step));
    const next = stepStart(all.filter((m) => m.step === nextStep));
    return next ? next.getTime() - start.getTime() : null;
}

function formatDuration(ms) {
    if (ms == null || ms < 0) {
        return "";
    }
    if (ms < 1000) {
        return ms + " ms";
    }
    const seconds = Math.round(ms / 1000);
    if (seconds < 60) {
        return seconds + " s";
    }
    return Math.floor(seconds / 60) + " min " + (seconds % 60) + " s";
}

/**
 * Name of a step without its number: "#5 Wait for Optimize" gives "Wait for Optimize"
 */
function stepLabel(step) {
    return String(step.name || "").replace(/^#\d+\s*/, "");
}

/**
 * Renders the steps of an operation as a table, one line per step: the number (#1), the step (bold, with under it the date and the
 * information received), and the status.
 *  - no message received for the step: empty status
 *  - an INFO received: the status is "in progress"
 *  - an ERROR received: the status is "error", the line is red
 *  - a message received for a later step (or the operation is finished): the step is successful, check icon, the line is light green
 *
 * @param steps      the steps of the API: [{number, name}]
 * @param messages   the messages of the API
 * @param finished   true when the operation is over (success or failure): the steps started without error are successful
 */
export function renderOperationSteps(steps, messages, finished) {
    if (!steps || steps.length === 0) {
        return null;
    }
    const all = messages || [];
    const highestStep = all.reduce((max, m) => (m.step != null && m.step > max ? m.step : max), 0);

    return (
        <table className="table table-sm" style={{marginTop: "12px"}}>
            <thead>
            <tr>
                <th></th>
                <th>Step</th>
                <th>Date</th>
                <th>Duration</th>
                <th></th>
            </tr>
            </thead>
            <tbody>
            {steps.map((step) => {
                const stepMessages = all.filter((m) => m.step === step.number);
                const hasError = stepMessages.some((m) => m.type === "ERROR");
                const started = stepMessages.length > 0;
                const done = !hasError && started && (highestStep > step.number || finished === true);
                let background = undefined;
                let status = null;
                if (hasError) {
                    background = "#f8d7da";
                    status = <span><XCircleFill color="#da1e28"/> Error</span>;
                } else if (done) {
                    background = "#d9f2dd";
                    status = <span><CheckCircleFill color="#198754"/> Done</span>;
                } else if (started) {
                    status = <span><HourglassSplit/> In progress</span>;
                }
                return (
                    <tr key={step.number}>
                        <td style={{whiteSpace: "nowrap", backgroundColor: background}}>#{step.number}</td>
                        <td style={{backgroundColor: background}}>
                            <strong>{stepLabel(step)}</strong>
                            {stepMessages.map((m, i) => (
                                <div key={i}>
                                    {m.date ? <div><em>{new Date(m.date).toLocaleString()}</em></div> : null}
                                    {messageLines(m).map((line, l) => <div key={l}>{line}</div>)}
                                    {m.documentationLink ?
                                        <a href={m.documentationLink} target="_blank" rel="noreferrer">Documentation</a> : null}
                                </div>
                            ))}
                        </td>
                        <td style={{whiteSpace: "nowrap", backgroundColor: background}}>{stepStart(stepMessages) ? stepStart(stepMessages).toLocaleString() : ""}</td>
                        <td style={{whiteSpace: "nowrap", backgroundColor: background}}>{formatDuration(stepDuration(step, all))}</td>
                        <td style={{whiteSpace: "nowrap", backgroundColor: background}}>{status}</td>
                    </tr>
                );
            })}
            </tbody>
        </table>
    );
}
