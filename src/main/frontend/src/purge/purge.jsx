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
import {Card} from "react-bootstrap";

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
            // the number of backups in the scope, after "Get scope" (null: not asked yet)
            numberOfBackup: null,
            // the ids of the backups selected in the list: the scope, then what the user selects or unselects
            selectedIds: new Set(),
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
                                <div style={{display: "flex", gap: "10px", marginTop: "10px", alignItems: "center"}}>
                                    <button type="button" className="btn btn-success" onClick={() => this.getScope()}>Get scope</button>
                                    {this.state.numberOfBackup !== null &&
                                        <span><b>{this.state.numberOfBackup}</b> backup(s) in the scope</span>}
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
                                 onToggle={(backupId) => this.toggleBackup(backupId)}/>

                <div className="row" style={{marginTop: "10px"}}>
                    <div style={{display: "flex", gap: "10px", alignItems: "center"}}>
                        <button type="button" className="btn btn-warning" disabled
                                title="The purge is not available yet: only the scope can be listed">Purge
                        </button>
                        <span>{this.state.selectedIds.size} backup(s) selected</span>
                    </div>
                </div>
            </div>
        );
    }

    /**
     * Ask Blueberry which backups will be purged (GET /api/purge/scope): the backups of the scope are selected in the list.
     * Nothing is deleted.
     */
    getScope() {
        let uri = 'blueberry/api/purge/scope?backupScope=' + this.state.purgeMode;
        if (this.state.purgeBackupId !== "") {
            uri += '&backupId=' + this.state.purgeBackupId;
        }
        if (this.state.purgeDateTime !== "") {
            // the date and time of the browser, sent as an instant
            uri += '&backupDate=' + encodeURIComponent(new Date(this.state.purgeDateTime).toISOString());
        }
        this.setState({status: ""});
        RestCallService.getInstance().getJson(uri, this, (httpPayload) => {
            const data = httpPayload.isError() ? null : httpPayload.getData();
            if (!data || data.error) {
                this.setState({status: "Error calculating the scope" + (data && data.errorMessage ? ": " + data.errorMessage : "")});
                return;
            }
            this.setState({
                numberOfBackup: data.numberOfBackup,
                selectedIds: new Set((data.backups || []).map((backup) => Number(backup.backupId)))
            });
        });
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
            this.setState({listBackups: httpPayload.getData().listBackups || []});
        }
    }

    setDisplayProperty(propertyName, propertyValue) {
        let displayObject = this.state.display;
        displayObject[propertyName] = propertyValue;
        this.setState({display: displayObject});
    }
}

export default Purge;
