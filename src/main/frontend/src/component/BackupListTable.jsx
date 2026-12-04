// -----------------------------------------------------------
//
// BackupListTable
//
// The list of backups, shared by the Backup page and the Restore page.
// Columns: Backup ID, Date, Status, Components, Missing, and Action.
// The Action column is displayed only if the page gives a renderAction function (Restore page).
// With the property selectable, a check box is in front of each line (selectedIds: the ids selected, onToggle(backupId): the user clicks);
// a selected line has a light red background.
// The Tag column (after the Backup ID) shows the tag of the backup; its icon opens a select box to keep only the lines with one tag.
// With the property purgeResults ({"<backupId>": {status: REMOVED or ERROR, message}}, the answer of the purge), a removed backup has no check
// box and a gray tag "removed" after its id; a backup in error has a red tag "Error" and its message.
// The Backup ID column can be sorted: the biggest ID at the end (default), or the newest on the top.
//
// -----------------------------------------------------------

import React from 'react';
import {Tag} from "carbon-components-react";
import {OverlayTrigger, Tooltip} from "react-bootstrap";
import {Funnel, FunnelFill, SortNumericDown, SortNumericUpAlt} from "react-bootstrap-icons";

class BackupListTable extends React.Component {

    constructor(props) {
        super(props);
        // by default the newest backup on the top (sorted by date)
        // sortBy: "id" (Backup ID) or "date" (Date column)
        this.state = {newestFirst: true, sortBy: "date", tagFilter: "", showTagFilter: false};
    }

    /**
     * The time of a row as a number (the date of the backup), 0 when the date is unknown
     */
    static timeOf(row) {
        const time = Date.parse(row.backupTime);
        return Number.isNaN(time) ? 0 : time;
    }

    /**
     * The rows sorted by backup ID (a number) or by date, according to the choice of the user
     */
    sortedRows() {
        const rows = this.props.rows;
        if (!rows) {
            return rows;
        }
        const direction = this.state.newestFirst ? -1 : 1;
        if (this.state.sortBy === "date") {
            return [...rows].sort((a, b) => direction * (BackupListTable.timeOf(a) - BackupListTable.timeOf(b))
                || direction * (Number(a.backupId) - Number(b.backupId)));
        }
        return [...rows].sort((a, b) => direction * (Number(a.backupId) - Number(b.backupId)));
    }

    /**
     * The rows kept by the filter on the tag (no filter: all)
     */
    filteredRows(rows) {
        if (!rows || !this.state.tagFilter) {
            return rows;
        }
        return rows.filter((row) => row.tag === this.state.tagFilter);
    }

    /**
     * The icon of the filter on the tag, and its select box: no filter, then all the tags of the list
     */
    renderTagFilter() {
        const tags = [...new Set((this.props.rows || []).map((row) => row.tag).filter((tag) => tag))].sort();
        const active = this.state.tagFilter !== "";
        return (
            <>
                <button type="button" className={"btn btn-link btn-sm p-0 ms-1" + (active ? "" : " text-muted")}
                        aria-label="Filter on a tag" title="Filter on a tag"
                        onClick={() => this.setState({showTagFilter: !this.state.showTagFilter})}>
                    {active ? <FunnelFill/> : <Funnel/>}
                </button>
                {this.state.showTagFilter &&
                    <div>
                        <select className="form-select form-select-sm" style={{maxWidth: "200px"}} value={this.state.tagFilter}
                                onChange={(event) => this.setState({tagFilter: event.target.value})}>
                            <option value="">no filter</option>
                            {tags.map((tag) => <option key={tag} value={tag}>{tag}</option>)}
                        </select>
                    </div>}
            </>
        );
    }

    renderSortButton(column) {
        // the arrow is active only on the column used for the sort
        const active = this.state.sortBy === column;
        const newestFirst = active && this.state.newestFirst;
        const what = column === "date" ? "Date" : "Backup ID";
        const tip = newestFirst
            ? "Newest backup on the top. Click to show the oldest on the top (sort by " + what + ")"
            : "Oldest backup on the top. Click to show the newest on the top (sort by " + what + ")";
        return (
            <OverlayTrigger placement="top" overlay={<Tooltip id={"tooltip-sort-" + column}>{tip}</Tooltip>}>
                <button type="button" className={"btn btn-link btn-sm p-0 ms-1" + (active ? "" : " text-muted")} aria-label={tip}
                        onClick={() => this.setState({sortBy: column, newestFirst: active ? !this.state.newestFirst : true})}>
                    {newestFirst ? <SortNumericUpAlt/> : <SortNumericDown/>}
                </button>
            </OverlayTrigger>
        );
    }

    render() {
        const rows = this.filteredRows(this.sortedRows());
        const renderAction = this.props.renderAction;
        const selectable = this.props.selectable === true;
        const selectedIds = this.props.selectedIds || new Set();
        const purgeResults = this.props.purgeResults || {};
        return (
            <table id="runnersTable" className="table is-hoverable is-fullwidth">
                <thead>
                <tr>
                    {selectable && <th></th>}
                    <th>Backup ID {this.renderSortButton("id")}</th>
                    <th>Tag {this.renderTagFilter()}</th>
                    <th>Date {this.renderSortButton("date")}</th>
                    <th>Status</th>
                    <th>Components</th>
                    <th>Missing</th>
                    {renderAction && <th>Action</th>}
                </tr>
                </thead>
                <tbody>
                {rows ? rows.map((row) => {
                    // the color is on the cells: the style of the table is above the one of the line
                    const purgeResult = purgeResults[String(row.backupId)];
                    const removed = purgeResult && purgeResult.status === "REMOVED";
                    const selected = selectable && !removed && selectedIds.has(Number(row.backupId));
                    const cell = selected ? {backgroundColor: "#f8d7da"} : undefined;
                    return (
                        <tr key={row.backupId}>
                            {selectable && <td style={cell}>
                                {!removed && <input type="checkbox" className="form-check-input" aria-label={"Select the backup " + row.backupId}
                                       checked={selected}
                                       onChange={() => this.props.onToggle && this.props.onToggle(Number(row.backupId))}/>}
                            </td>}
                            <td style={cell}>{row.backupId}
                                {removed && <Tag type="gray" style={{marginLeft: "6px"}}>removed</Tag>}
                                {purgeResult && purgeResult.status === "ERROR" && <>
                                    <Tag type="red" style={{marginLeft: "6px"}}>Error</Tag>
                                    <div className="text-danger" style={{fontSize: "0.8rem"}}>{purgeResult.message}</div>
                                </>}
                            </td>
                            <td style={cell}>{row.tag ? <Tag type="cyan">{row.tag}</Tag> : null}</td>
                            <td style={cell}>{row.backupTime}</td>
                            <td style={cell}>{this.renderStatusTag(row)}</td>
                            <td style={cell}>{this.renderComponents(row)}</td>
                            <td style={cell}>{this.renderMissing(row)}</td>
                            {renderAction && <td style={cell}>{renderAction(row)}</td>}
                        </tr>
                    );
                }) : null}
                </tbody>
            </table>
        );
    }

    renderStatusTag(row) {
        const status = row.backupStatus;
        if (status === "PARTIALBACKUP" || row.complete === false) {
            return <Tag type="red">Partial</Tag>;
        }
        if (status === "COMPLETED" || row.complete === true) {
            return <Tag type="green">Complete</Tag>;
        }
        if (status === "INPROGRESS") {
            return <Tag type="blue">In progress</Tag>;
        }
        if (status === "FAILED") {
            return <Tag type="red">Failed</Tag>;
        }
        return <Tag type="gray">{status || "Unknown"}</Tag>;
    }

    renderComponents(row) {
        const components = row.presentComponents && row.presentComponents.length > 0
            ? row.presentComponents
            : row.components;
        return components && components.map((component, index) =>
            <Tag key={index} type="blue">{component}</Tag>);
    }

    renderMissing(row) {
        if (row.missingComponents && row.missingComponents.length > 0) {
            return row.missingComponents.map((component, index) =>
                <Tag key={"m" + index} type="red">missing {component}</Tag>);
        }
        return <span className="text-muted">None</span>;
    }
}

export default BackupListTable;
