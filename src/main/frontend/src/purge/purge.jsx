// -----------------------------------------------------------
//
// Purge
//
// Two cards on the first line: "Manual purge" and "Scheduler purge", then the list of the current backups
// (the same list as the Backup and the Restore pages).
//
// -----------------------------------------------------------

import React from 'react';
import RestCallService from "../services/RestCallService";
import BackupListTable from "../component/BackupListTable";
import {Button} from "carbon-components-react";
import {ArrowRepeat} from "react-bootstrap-icons";
import {Card, Modal} from "react-bootstrap";

class Purge extends React.Component {

    constructor(_props) {
        super();
        this.state = {
            listBackups: [],
            // Manual purge: the backup id and how it is used (UNIQUE: this backup only, BEFORE: all the backups up to this id, included)
            purgeBackupId: "",
            purgeMode: "UNIQUE",
            // the date and time (local) of the second criterion: the backups up to this time, included
            purgeDateTime: "",
            // the third criterion, the tag: "" (no filter), NO_TAG (the backups without tag), or one tag
            purgeTag: "",
            // the fourth criterion: "" (no filter), PARTIAL or COMPLETE
            purgeCompleteness: "",
            // the number of backups selected, after "Select backups" (null: not asked yet)
            numberOfBackup: null,
            // the ids of the backups selected in the list: the scope, then what the user selects or unselects
            selectedIds: new Set(),
            // the confirmation window of the purge
            showConfirm: false,
            // the answer of the purge: {"<backupId>": {status: REMOVED or ERROR, message}}
            purgeResults: {},
            status: "",
            display: {loading: false}
        };
        this.refreshListBackup = this.refreshListBackup.bind(this);
        this.refreshListBackupCallback = this.refreshListBackupCallback.bind(this);
    }

    componentDidMount() {
        this.refreshListBackup();
    }

    render() {
        return (
            <div className="page-wrapper">
                <div className="row" style={{marginTop: "10px"}}>
                    <div className="col-md-6">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>
                                Manual purge
                            </Card.Header>
                            <Card.Body>
                                <div className="row" style={{marginBottom: "10px"}}>
                                    <label className="col-md-3 col-form-label" htmlFor="purgeBackupId"><b>BackupId</b></label>
                                    <div className="col-md-4">
                                        <input id="purgeBackupId" type="text" className="form-control" inputMode="numeric"
                                               value={this.state.purgeBackupId}
                                               onChange={(e) => this.setState({purgeBackupId: e.target.value.replace(/[^0-9]/g, "")})}/>
                                    </div>
                                    <div className="col-md-5">
                                        <select className="form-select" aria-label="How the BackupId is used"
                                                value={this.state.purgeMode}
                                                onChange={(e) => this.setState({purgeMode: e.target.value})}>
                                            <option value="UNIQUE">unique number</option>
                                            <option value="BEFORE">Purge all BEFORE this number, included</option>
                                        </select>
                                    </div>
                                </div>
                                <div className="row" style={{marginBottom: "10px"}}>
                                    <label className="col-md-3 col-form-label" htmlFor="purgeDateTime"><b>Purge</b></label>
                                    <div className="col-md-4">
                                        <input id="purgeDateTime" type="datetime-local" className="form-control"
                                               value={this.state.purgeDateTime}
                                               onChange={(e) => this.setState({purgeDateTime: e.target.value})}/>
                                    </div>
                                    <div className="col-md-5 text-muted" style={{alignSelf: "center"}}>
                                        all the backups up to this date and time, included
                                    </div>
                                </div>
                                <div className="row" style={{marginBottom: "10px"}}>
                                    <label className="col-md-3 col-form-label" htmlFor="purgeTag"><b>Tag</b></label>
                                    <div className="col-md-4">
                                        <select id="purgeTag" className="form-select" value={this.state.purgeTag}
                                                onChange={(e) => this.setState({purgeTag: e.target.value})}>
                                            <option value="">No filter</option>
                                            <option value="NO_TAG">No tag</option>
                                            {this.tagsOfList().map((tag) => <option key={tag} value={tag}>{tag}</option>)}
                                        </select>
                                    </div>
                                    <div className="col-md-5 text-muted" style={{alignSelf: "center"}}>
                                        only the backups without tag, or with this tag
                                    </div>
                                </div>
                                <div className="row" style={{marginBottom: "10px"}}>
                                    <label className="col-md-3 col-form-label" htmlFor="purgeCompleteness"><b>Completeness</b></label>
                                    <div className="col-md-4">
                                        <select id="purgeCompleteness" className="form-select" value={this.state.purgeCompleteness}
                                                onChange={(e) => this.setState({purgeCompleteness: e.target.value})}>
                                            <option value="">No filter</option>
                                            <option value="PARTIAL">Partial</option>
                                            <option value="COMPLETE">Complete</option>
                                        </select>
                                    </div>
                                    <div className="col-md-5 text-muted" style={{alignSelf: "center"}}>
                                        only the partial backups, or the complete ones
                                    </div>
                                </div>
                                <div style={{display: "flex", gap: "10px", marginTop: "10px", alignItems: "center"}}>
                                    <button type="button" className="btn btn-success" onClick={() => this.selectBackups()}
                                            title="Select in the list the backups which match all the criteria above (nothing is deleted)">
                                        Select backups
                                    </button>
                                    <span className="text-muted">in the list, the backups matching all the criteria</span>
                                    {this.state.numberOfBackup !== null &&
                                        <span><b>{this.state.numberOfBackup}</b> backup(s) selected</span>}
                                </div>
                            </Card.Body>
                        </Card>
                    </div>
                    <div className="col-md-6">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>
                                Scheduler purge
                            </Card.Header>
                            <Card.Body>
                            </Card.Body>
                        </Card>
                    </div>
                </div>

                <div className="row" style={{marginTop: "10px"}}>
                    <Button className="btn btn-success btn-sm"
                            onClick={() => this.refreshListBackup()}
                            disabled={this.state.display.loading}>
                        <ArrowRepeat/> Refresh
                    </Button>
                    {this.state.status && <span className="text-danger" style={{marginLeft: "10px"}}>{this.state.status}</span>}
                </div>

                <BackupListTable rows={this.state.listBackups}
                                 selectable={true}
                                 selectedIds={this.state.selectedIds}
                                 purgeResults={this.state.purgeResults}
                                 onToggle={(backupId) => this.toggleBackup(backupId)}/>

                <div className="row" style={{marginTop: "10px"}}>
                    <div style={{display: "flex", gap: "10px", alignItems: "center"}}>
                        <button type="button" className="btn btn-warning"
                                disabled={this.state.selectedIds.size === 0 || this.state.display.loading}
                                title="Delete the selected backups"
                                onClick={() => this.setState({showConfirm: true})}>Purge
                        </button>
                        <span>{this.state.selectedIds.size} backup(s) selected</span>
                    </div>
                </div>

                <Modal show={this.state.showConfirm} onHide={() => this.setState({showConfirm: false})} centered>
                    <Modal.Header closeButton>
                        <Modal.Title>Confirm the purge</Modal.Title>
                    </Modal.Header>
                    <Modal.Body>
                        Delete <b>{this.state.selectedIds.size}</b> backup(s) in Zeebe, in the secondary storage and in Optimize?
                        <br/>This can't be undone.
                    </Modal.Body>
                    <Modal.Footer>
                        <button type="button" className="btn btn-secondary" onClick={() => this.setState({showConfirm: false})}>Cancel</button>
                        <button type="button" className="btn btn-danger" onClick={() => this.purge()}>Purge</button>
                    </Modal.Footer>
                </Modal>
            </div>
        );
    }

    /**
     * The user confirmed: delete the selected backups (POST /api/purge/delete). The answer gives, for each backup, REMOVED or ERROR: the list
     * shows it, the removed backups can't be selected any more.
     */
    purge() {
        const backupIds = [...this.state.selectedIds];
        this.setState({showConfirm: false, status: ""});
        this.setDisplayProperty("loading", true);
        RestCallService.getInstance().postJson('blueberry/api/purge/delete?', {backupIds: backupIds}, this, (httpPayload) => {
            this.setDisplayProperty("loading", false);
            const data = httpPayload.isError() ? null : httpPayload.getData();
            if (!data || data.error) {
                this.setState({status: "Error during the purge" + (data && data.errorMessage ? ": " + data.errorMessage : "")});
                return;
            }
            const selectedIds = new Set(this.state.selectedIds);
            Object.keys(data).forEach((id) => {
                if (data[id].status === "REMOVED") {
                    selectedIds.delete(Number(id));
                }
            });
            this.setState({purgeResults: {...this.state.purgeResults, ...data}, selectedIds: selectedIds, numberOfBackup: null});
        });
    }

    /**
     * All the tags of the list of backups, sorted
     */
    tagsOfList() {
        return [...new Set(this.state.listBackups.map((row) => row.tag).filter((tag) => tag))].sort();
    }

    /**
     * Select in the list the backups which match all the criteria: the backup id, the date and the tag.
     * The backup id and the date are calculated by Blueberry (GET /api/purge/scope). The tag and the completeness are applied on the list.
     * With only these two, all the backups of the list are candidates. Nothing is deleted.
     */
    selectBackups() {
        const hasScopeCriterion = this.state.purgeBackupId !== "" || this.state.purgeDateTime !== "";
        const tag = this.state.purgeTag;
        this.setState({status: ""});
        if ((tag !== "" || this.state.purgeCompleteness !== "") && !hasScopeCriterion) {
            // only the tag and the completeness
            this.applyFilters(this.state.listBackups.map((row) => Number(row.backupId)));
            return;
        }
        let uri = 'blueberry/api/purge/scope?backupScope=' + this.state.purgeMode;
        if (this.state.purgeBackupId !== "") {
            uri += '&backupId=' + this.state.purgeBackupId;
        }
        if (this.state.purgeDateTime !== "") {
            // the date and time of the browser, sent as an instant
            uri += '&backupDate=' + encodeURIComponent(new Date(this.state.purgeDateTime).toISOString());
        }
        RestCallService.getInstance().getJson(uri, this, (httpPayload) => {
            const data = httpPayload.isError() ? null : httpPayload.getData();
            if (!data || data.error) {
                this.setState({status: "Error selecting the backups" + (data && data.errorMessage ? ": " + data.errorMessage : "")});
                return;
            }
            this.applyFilters((data.backups || []).map((backup) => Number(backup.backupId)));
        });
    }

    /**
     * Keep, in the candidates, the backups which match the tag and the completeness criteria, and select them in the list
     */
    applyFilters(candidateIds) {
        const tag = this.state.purgeTag;
        const tagById = new Map(this.state.listBackups.map((row) => [Number(row.backupId), row.tag || ""]));
        const completeness = this.state.purgeCompleteness;
        const rowById = new Map(this.state.listBackups.map((row) => [Number(row.backupId), row]));
        // same rule as the status of the list: partial when the backup is PARTIALBACKUP or not complete
        const isPartial = (row) => row.backupStatus === "PARTIALBACKUP" || row.complete === false;
        const isComplete = (row) => !isPartial(row) && (row.backupStatus === "COMPLETED" || row.complete === true);
        const ids = candidateIds.filter((id) => {
            const backupTag = tagById.get(id) || "";
            const tagOk = tag === "" || (tag === "NO_TAG" ? backupTag === "" : backupTag === tag);
            const row = rowById.get(id);
            const completenessOk = completeness === "" || (row !== undefined && (completeness === "PARTIAL" ? isPartial(row) : isComplete(row)));
            return tagOk && completenessOk;
        });
        this.setState({numberOfBackup: ids.length, selectedIds: new Set(ids)});
    }

    /**
     * The user selects or unselects a backup of the list
     */
    toggleBackup(backupId) {
        const selectedIds = new Set(this.state.selectedIds);
        if (selectedIds.has(backupId)) {
            selectedIds.delete(backupId);
        } else {
            selectedIds.add(backupId);
        }
        this.setState({selectedIds: selectedIds});
    }

    refreshListBackup() {
        const tz = new Date().getTimezoneOffset();
        let uri = 'blueberry/api/backup/list?timezoneoffset=' + tz;
        this.setDisplayProperty("loading", true);
        this.setState({status: ""});
        RestCallService.getInstance().getJson(uri, this, this.refreshListBackupCallback);
    }

    refreshListBackupCallback(httpPayload) {
        this.setDisplayProperty("loading", false);
        if (httpPayload.isError()) {
            this.setState({status: "Error loading backups"});
        } else {
            // a new list: the result of the last purge is shown no more
            this.setState({listBackups: httpPayload.getData().listBackups || [], purgeResults: {}});
        }
    }

    setDisplayProperty(propertyName, propertyValue) {
        let displayObject = this.state.display;
        displayObject[propertyName] = propertyValue;
        this.setState({display: displayObject});
    }
}

export default Purge;
