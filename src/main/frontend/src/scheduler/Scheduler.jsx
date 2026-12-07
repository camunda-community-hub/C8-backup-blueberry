// -----------------------------------------------------------
//
// Scheduler
//
// Two cards: the backup scheduler and the purge scheduler. One call: GET blueberry/api/scheduler/status
//
// -----------------------------------------------------------

import React from 'react';
import {Card} from "react-bootstrap";
import RestCallService from "../services/RestCallService";
import ControllerPage from "../component/ControllerPage";
import BackupListTable from "../component/BackupListTable";
import BackupStatusTag from "../component/BackupStatusTag";
import {origin} from "../component/BackupConfigurationCard";
import {Button, InlineNotification, Tag} from "carbon-components-react";
import {ArrowRepeat, CalendarEvent, Terminal} from "react-bootstrap-icons";

class Scheduler extends React.Component {

    constructor(_props) {
        super();
        this.state = {openParams: {}, listBackups: [], backup: null, purge: null, status: "", display: {loading: false}};
        this.refresh = this.refresh.bind(this);
    }

    componentDidMount() {
        this.refresh();
        // Automatic refresh every minute, as the dashboard does (the schedulers wake up every minute)
        this.intervalId = setInterval(() => {
            if (!this.state.display.loading) {
                this.refresh();
            }
        }, 60000);
    }

    // Cleanup to clear the interval when the component unmounts
    componentWillUnmount() {
        clearInterval(this.intervalId);
    }

    refresh() {
        this.setState({status: "", display: {loading: true}});
        const tz = new Date().getTimezoneOffset();
        RestCallService.getInstance().getJson('blueberry/api/scheduler/status?timezoneoffset=' + tz, this, (httpPayload) => {
            const data = httpPayload.isError() ? null : httpPayload.getData();
            if (!data || data.error) {
                this.setState({status: "Error loading the schedulers" + (data && data.errorMessage ? ": " + data.errorMessage : ""), display: {loading: false}});
                return;
            }
            this.setState({backup: data.backup, purge: data.purge, display: {loading: false}});
        });
        // the list of backups, the same as the Backup page
        RestCallService.getInstance().getJson('blueberry/api/backup/list?timezoneoffset=' + tz, this, (httpPayload) => {
            if (!httpPayload.isError()) {
                this.setState({listBackups: httpPayload.getData().listBackups || []});
            }
        });
    }

    /**
     * A line: label, value, and when a parameter of the configuration gives the value, an icon: a click shows the name of the parameter
     */
    line(label, value, parameter) {
        const open = this.state.openParams[label] === true;
        return (
            <div className="row" style={{marginBottom: "6px"}}>
                <div className="col-md-5"><b>{label}</b></div>
                <div className="col-md-7">
                    {value === null || value === undefined || value === "" ? "-" : value}
                    {parameter && <span style={{marginLeft: "8px", cursor: "pointer"}} title="Show the parameter"
                                        onClick={() => this.setState({openParams: {...this.state.openParams, [label]: !open}})}>
                        <Terminal/>
                    </span>}
                    {parameter && open &&
                        <pre style={{background: "rgb(244, 244, 244)", border: "1px solid rgb(208, 208, 208)", borderRadius: "4px", padding: "10px", margin: "6px 0 0 0", fontSize: "0.85rem", whiteSpace: "pre-wrap"}}><code>{parameter}</code></pre>}
                </div>
            </div>
        );
    }

    /**
     * The messages of a scheduler: a table time / message, the newest first
     */
    messageTable(rows) {
        if (!rows || rows.length === 0) {
            return <div className="text-muted" style={{marginTop: "10px"}}>No message during the last 24 hours</div>;
        }
        return (
            <table className="table table-sm" style={{marginTop: "10px", fontSize: "0.85rem"}}>
                <thead>
                <tr>
                    <th style={{whiteSpace: "nowrap"}}>Time</th>
                    <th>Message</th>
                </tr>
                </thead>
                <tbody>
                {rows.map((row, index) => (
                    <tr key={index}>
                        <td style={{whiteSpace: "nowrap"}}>{row.time}</td>
                        <td>{row.message}</td>
                    </tr>
                ))}
                </tbody>
            </table>
        );
    }

    /**
     * A parameter of the cluster (an entry {name, value, origine, command}): its value, the tag cluster / config, and the icon with its command
     */
    clusterLine(entry) {
        if (!entry) {
            return null;
        }
        return this.line(entry.name, entry.value ? <span><strong>{String(entry.value)}</strong> {origin(entry.origine)}</span> : "", entry.command);
    }

    /**
     * A line to separate the groups of lines
     */
    separator() {
        return <hr style={{border: 0, borderTop: "1px solid #e0e0e0", margin: "12px 0"}}/>;
    }

    statusBadge(status) {
        const color = status === "disabled" ? "secondary" : (status === "in progress" ? "warning" : "success");
        return <span className={"badge bg-" + color}>{status}</span>;
    }

    render() {
        const backup = this.state.backup;
        const purge = this.state.purge;
        return (
            <div className="page-wrapper">
                <div className="row" style={{width: "100%"}}>
                    <div className="col-md-10">
                        <h1 className="title"><CalendarEvent/> Scheduler</h1>
                        <InlineNotification kind="info" hideCloseButton="true" lowContrast="false">
                            Blueberry can start a backup at intervals, and purge the old backups. See blueberry.scheduler in the configuration.
                        </InlineNotification>
                    </div>
                </div>
                <div className="row" style={{marginTop: "10px"}}>
                    <Button className="btn btn-success btn-sm" onClick={this.refresh} disabled={this.state.display.loading}>
                        <ArrowRepeat/> Refresh
                    </Button>
                    {this.state.status && <span className="text-danger" style={{marginLeft: "10px"}}>{this.state.status}</span>}
                </div>
                <div className="row" style={{width: "100%"}}>
                    <div className="col-md-12">
                        <ControllerPage error={false} errorMessage="" loading={this.state.display.loading}/>
                    </div>
                </div>
                <div className="row" style={{marginTop: "10px"}}>
                    <div className="col-md-6">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>Backup scheduler</Card.Header>
                            <Card.Body>
                                {backup && <div>
                                    {this.line("Scheduler", this.statusBadge(backup.status), backup.configuration.status)}
                                    {this.line("Scheduler cron", backup.cron ? backup.cron + " (" + backup.timezone + ")" : "", backup.configuration.cron + (backup.configuration.timezone ? ", " + backup.configuration.timezone : ""))}
                                    {this.line("Next execution at", backup.nextExecution, backup.configuration.nextExecution)}
                                    {this.line("Tag", backup.tag ? <Tag type="cyan">{backup.tag}</Tag> : "", backup.configuration.tag)}
                                    {this.line("Last backup ID", backup.lastBackupId, backup.configuration.lastBackupId)}
                                    {this.line("Backup status", backup.lastBackupStatus ? <BackupStatusTag status={backup.lastBackupStatus}/> : "", backup.configuration.lastBackupStatus)}
                                    {this.separator()}
                                    {this.clusterLine(backup.cluster.backupmode)}
                                    {this.clusterLine(backup.cluster.scheduler)}
                                    {this.messageTable(backup.lastExecutionMessage)}
                                </div>}
                            </Card.Body>
                        </Card>
                    </div>
                    <div className="col-md-6">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>Purge scheduler</Card.Header>
                            <Card.Body>
                                {purge && <div>
                                    {this.line("Scheduler", this.statusBadge(purge.status), purge.configuration.status)}
                                    {this.line("Scheduler retention period", purge.retention, purge.configuration.retention)}
                                    {this.line("Keep partial backup consistent", purge.keepPartialBackupConsistent ? "true" : "false", purge.configuration.keepPartialBackupConsistent)}
                                    {this.line("Oldest backup", purge.oldestBackupTime ? purge.oldestBackupTime + " (backup " + purge.oldestBackupId + ")" : "", purge.configuration.oldestBackup)}
                                    {this.separator()}
                                    {this.clusterLine(purge.cluster.retention)}
                                    {this.messageTable(purge.lastExecutionMessage)}
                                </div>}
                            </Card.Body>
                        </Card>
                    </div>
                </div>
                <BackupListTable rows={this.state.listBackups}/>
            </div>
        );
    }
}

export default Scheduler;
