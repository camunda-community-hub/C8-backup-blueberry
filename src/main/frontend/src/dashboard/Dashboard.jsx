// -----------------------------------------------------------
//
// Dashboard
//
// Manage the dashboard. Root component
//
// -----------------------------------------------------------

import React from 'react';

import {Button, InlineNotification, Tag} from "carbon-components-react";
import {Card} from 'react-bootstrap';
import Chart from "../component/Chart";
import BackupTimeline from "../component/BackupTimeline";
import OverlayTrigger from "react-bootstrap/OverlayTrigger";
import RestCallService from "../services/RestCallService";
import {ArrowRepeat, Speedometer2, Terminal} from "react-bootstrap-icons";
import Tooltip from "react-bootstrap/Tooltip";


class Dashboard extends React.Component {


    constructor(_props) {
        super();
        this.state = {
            dashboard: {
                cluster: {
                    clusterSize: "",
                    partitionsCount: "",
                    replicationfactor: "",
                    statusCluster: "ACTIVE",
                    statusLabel: ""
                },
                backup: {
                    history: [],
                    latest: {present: false},
                    statusBackup: "",
                    step: "",
                    inProgressBackupId: null,
                    backupsCount: 0,
                    backupsComplete: 0,
                    backupsPartial: 0,
                    backupsFailed: 0
                },
                configuration: {
                    statusConfiguration: "CORRECT",
                    secondaryStorage: "",
                    cluster: "",
                    backupMode: "",
                    backupRetention: "",
                    elasticsearch: "disabled",
                    optimize: "enabled",
                },
                scheduler: {
                    statusScheduler: "INACTIF",
                    cron: "",
                    next: "",
                    delay: ""
                }

            },
            connection: {
                zeebe: {connection: "VERIFICATION_IN_PROGRESS"},
                elasticsearch: {connection: "VERIFICATION_IN_PROGRESS"},
                secondaryStorage: {connection: "VERIFICATION_IN_PROGRESS"},
                cluster: {connection: "VERIFICATION_IN_PROGRESS"},
                optimize: {connection: "VERIFICATION_IN_PROGRESS"},
                status: ""
            },
            display: {
                loading: true
            },


        };
        this.schedule = this.schedule.bind(this);
        this.setDisplayProperty = this.setDisplayProperty.bind(this);
    }

    componentDidMount() {
        this.refreshDashboard();
        this.checkConnection();

        // Set up the interval to call schedule() every 30 seconds
        this.intervalId = setInterval(this.schedule, 120000);
        this.intervalConnectionId = setInterval(() => {
            this.checkConnection();
        }, 60000); // 60 seconds
    }

    // Cleanup to clear the interval when the component unmounts
    componentWillUnmount() {
        console.log("Dashboard: componentWillUnmount");
        clearInterval(this.intervalId);
        clearInterval(this.intervalConnectionId);
    }

    render() {
        // console.log("dashboard.render display="+JSON.stringify(this.state.display));
        return (<div className="page-wrapper">

                <div className="row" style={{width: "100%"}}>
                    <div className="col-md-10">
                        <h1 className="title"><Speedometer2/> Dashboard</h1>
                        <InlineNotification kind="info" hideCloseButton="true" lowContrast="false">
                            Backup timeline uses the merged list from all components. Refresh loads live data;
                            the page also auto-refreshes every 2 minutes (connections every 60 seconds).
                        </InlineNotification>
                        {this.state.dashboard.backup.statusBackup === "INPROGRESS" &&
                            <InlineNotification kind="warning" hideCloseButton="true" lowContrast="false"
                                                style={{marginTop: "8px"}}>
                                Backup in progress
                                {this.state.dashboard.backup.inProgressBackupId != null &&
                                    <> (ID {this.state.dashboard.backup.inProgressBackupId})</>}
                                {this.state.dashboard.backup.step && <> — {this.state.dashboard.backup.step}</>}
                            </InlineNotification>}
                    </div>

                    <div className="col-md-2">
                        <Button className="btn btn-success btn-sm"
                                onClick={() => {
                                    this.refreshDashboard();
                                    this.checkConnection()
                                }}
                                disabled={this.state.display.loading}>
                            <ArrowRepeat/> Refresh
                        </Button>
                    </div>

                </div>

                <div className="row" style={{width: "100%", marginTop: "10px"}}>
                    <div className="col-md-12">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Backup timeline</Card.Header>
                            <Card.Body>
                                {(!this.state.dashboard.backup.history ||
                                    this.state.dashboard.backup.history.length === 0) &&
                                    <p className="text-muted mb-2">
                                        No backups in the merged list yet. Start a backup from the Backup tab, or
                                        check component connectivity below if you expect existing backups.
                                    </p>}
                                <BackupTimeline timeline={this.getTimeline(this.state.dashboard.backup)}/>
                                <div style={{marginTop: "8px", fontSize: "0.85rem"}}>
                                    <Tag type="green">Complete</Tag>{" "}
                                    <Tag type="magenta">Partial</Tag>{" "}
                                    <Tag type="blue">In progress</Tag>{" "}
                                    <Tag type="red">Failed</Tag>{" "}
                                    <Tag type="gray">Unknown</Tag>
                                </div>
                            </Card.Body>
                        </Card>
                    </div>
                </div>
                <div className="row" style={{width: "100%", marginTop: "10px"}}>
                    <div className="col-md-4">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Backup</Card.Header>
                            <Card.Body>
                                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                                    <tr>
                                        <td style={{verticalAlign: "middle"}}>Status</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.backup.statusBackup === "READY"
                                                ? <Tag type="green">Processing</Tag>
                                                : this.state.dashboard.backup.statusBackup === "RECOVERY"
                                                    ? <Tag type="purple">Recovery mode</Tag>
                                                    : this.renderConnectionTag(this.state.dashboard.backup.statusBackup)}
                                            <br/>
                                            {this.state.dashboard.backup.step}
                                        </td>
                                    </tr>
                                    {this.state.dashboard.backup.latest?.present &&
                                        <tr>
                                            <td>Latest backup</td>
                                            <td style={{textAlign: "right"}}>
                                                {this.state.dashboard.backup.latest.backupId}
                                                <br/>
                                                {this.renderConnectionTag(this.state.dashboard.backup.latest.status)}
                                                {this.state.dashboard.backup.latest.backupTime &&
                                                    <><br/><span
                                                        className="text-muted">{new Date(this.state.dashboard.backup.latest.backupTime).toLocaleString()}</span></>}
                                            </td>
                                        </tr>}
                                    <tr>
                                        <td>Total number of backups</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.backup.backupsCount}</td>
                                    </tr>
                                    <tr>
                                        <td>backup complete</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.backup.backupsComplete}</td>
                                    </tr>
                                    <tr>
                                        <td>backup partial</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.backup.backupsPartial}</td>
                                    </tr>
                                    <tr>
                                        <td>backup failed</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.backup.backupsFailed}</td>
                                    </tr>
                                    <tr>
                                        <td>Next execution</td>
                                        <td>
                                            {this.state.dashboard.scheduler.next}<br/>
                                            in&nbsp;
                                            {this.state.dashboard.scheduler.delay}
                                        </td>
                                    </tr>
                                </table>
                            </Card.Body>
                        </Card>
                    </div>
                    <div className="col-md-4">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Configuration</Card.Header>
                            <Card.Body>
                                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                                    <tr>
                                        <td>Status</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.renderConnectionTag(this.state.dashboard.configuration.statusConfiguration)}

                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Secondary storage</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.configuration.secondaryStorage || "Unknown"}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Cluster</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.configuration.cluster || "Unknown"}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Backup mode</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.configuration.backupMode
                                                ? this.state.dashboard.configuration.backupMode.toLowerCase()
                                                : "Unknown"}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Backup retention period</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.configuration.backupRetention || "Unknown"}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Scheduler</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.scheduler.statusScheduler === "ACTIVE" &&
                                                <Tag type="green">Active</Tag>}
                                            {this.state.dashboard.scheduler.statusScheduler !== "ACTIVE" &&
                                                <Tag type="gray">Inactive</Tag>}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Scheduler Cron</td>
                                        <td>
                                            {this.state.dashboard.scheduler.cron}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>ElasticSearch For Optimize</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.configuration.elasticsearch === "enabled" &&
                                                <Tag type="green">enabled</Tag>}
                                            {this.state.dashboard.configuration.elasticsearch !== "enabled" &&
                                                <Tag type="gray">disabled</Tag>}
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Optimize</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.state.dashboard.configuration.optimize === "enabled" &&
                                                <Tag type="green">enabled</Tag>}
                                            {this.state.dashboard.configuration.optimize !== "enabled" &&
                                                <Tag type="gray">disabled</Tag>}
                                        </td>
                                    </tr>
                                </table>
                            </Card.Body>
                        </Card>
                    </div>
                    <div className="col-md-4">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Cluster
                                parameters</Card.Header>
                            <Card.Body>
                                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                                    <tr>
                                        <td style={{verticalAlign: "middle"}}>Zeebe exporters</td>
                                        <td style={{textAlign: "center"}}>
                                            {this.renderConnectionTag(this.state.dashboard.cluster.statusCluster)}
                                            <br/>
                                            <span className="text-muted">{this.state.dashboard.cluster.statusLabel}</span>
                                        </td>
                                    </tr>
                                    <tr>
                                        <td>Zeebe version</td>
                                        <td style={{textAlign: "right"}}>{this.state.connection?.zeebeVersion || ""}</td>
                                    </tr>
                                    <tr>
                                        <td>Cluster Size</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.cluster.clusterSize}</td>
                                    </tr>
                                    <tr>
                                        <td>Partitions</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.cluster.partitionsCount}</td>
                                    </tr>
                                    <tr>
                                        <td>Replication Factor</td>
                                        <td style={{textAlign: "right"}}>{this.state.dashboard.cluster.replicationfactor}</td>
                                    </tr>
                                </table>
                            </Card.Body>
                        </Card>
                    </div>
                </div>

                <div className="row" style={{width: "100%", marginTop: "10px"}}>
                    <div className="col-md-12">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Connection</Card.Header>
                            <Card.Body>
                                <table style={{
                                    borderCollapse: "separate",
                                    borderSpacing: "10px",
                                    tableLayout: "fixed",
                                    width: "100%"
                                }}>
                                    <tr>
                                        <td style={{textAlign: "center"}}>
                                            {this.renderConnection("Zeebe", this.state.connection?.zeebe)}
                                        </td>
                                        <td style={{textAlign: "center"}}>
                                            {this.renderConnection("Zeebe Actuator", this.state.connection?.zeebeActuator)}
                                        </td>
                                        <td style={{textAlign: "center"}}>
                                            {this.renderConnection("Secondary Storage", this.state.connection?.secondaryStorage)}
                                        </td>
                                        <td style={{textAlign: "center"}}>
                                            {this.renderConnection("Cluster", this.state.connection?.cluster)}
                                        </td>
                                        {this.state.dashboard.configuration.optimize === "enabled" &&
                                            <td>
                                                {this.renderConnection("Optimize", this.state.connection?.optimize)}
                                            </td>}
                                        {this.state.dashboard.configuration.elasticsearch === "enabled" &&
                                            <td>
                                                {this.renderConnection("ElasticSearch for Optimize", this.state.connection?.elasticsearch)}
                                            </td>}
                                    </tr>
                                    <tr>
                                        <td colSpan="4">
                                            {this.state.connection.status}
                                        </td>
                                    </tr>
                                </table>
                            </Card.Body>
                        </Card>
                    </div>
                </div>
            </div>
        )

    }


    refreshDashboard = () => {
        let uri = 'blueberry/api/dashboard/all?forceRefresh=true';
        console.log("DashBoard.refreshDashboard http[" + uri + "]");

        this.setDisplayProperty("loading", true);
        this.setState({status: ""});
        var restCallService = RestCallService.getInstance();
        restCallService.getJson(uri, this, this.refreshDashboardCallback);
    }

    refreshDashboardCallback = (httpPayload) => {
        console.log("DashBoard.refreshDashboardCallback");

        this.setDisplayProperty("loading", false);
        if (httpPayload.isError()) {
            console.log("Dashboard.refreshDashboardCallback: error " + httpPayload.getError());
            this.setState({status: "Error"});
        } else {

            this.setState({dashboard: httpPayload.getData()});

        }
    }

    /**
     * Set the display property
     * @param propertyName name of the property
     * @param propertyValue the value
     */
    setDisplayProperty = (propertyName, propertyValue) => {
        let displayObject = this.state.display;
        displayObject[propertyName] = propertyValue;
        this.setState({display: displayObject});
    }

    schedule() {
        let uri = 'blueberry/api/dashboard/all?forceRefresh=false';
        console.log("DashBoard.schedule Schedule http[" + uri + "]");

        this.setDisplayProperty("loading", true);
        this.setState({status: ""});
        var restCallService = RestCallService.getInstance();
        restCallService.getJson(uri, this, this.refreshDashboardCallback);
    }


    checkConnection() {
        let uri = 'blueberry/api/dashboard/checkConnection?';
        console.log("DashBoard.checkConnection http[" + uri + "]");

        this.setState({status: ""});
        var restCallService = RestCallService.getInstance();
        restCallService.getJson(uri, this, this.checkConnectionCallback);
    }

    checkConnectionCallback = (httpPayload) => {
        console.log("DashBoard.checkConnectionCallback");

        if (httpPayload.isError()) {
            console.log("Dashboard.refreshDashboardCallback: error " + httpPayload.getError());
            this.setState({status: "Error"});
        } else {
            this.setState({connection: httpPayload.getData()});
        }
    }


    renderConnectionTag(status) {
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
                return <Tag type="blue">In progress</Tag>

            case "PARTIALBACKUP":
                return <Tag type="magenta">Partial</Tag>

            case "COMPLETED":
                return <Tag type="green">Complete</Tag>

            case "FAILED":
                return <Tag type="red">Failed</Tag>

            case "CORRECT":
                return <Tag type="green">Correct</Tag>

            case "ACTIF":
                return <Tag type="green">Started</Tag>

            case "INACTIF":
                return <Tag type="gray">Pause</Tag>

            default:
                return <Tag type="gray">Unknown</Tag>;
        }
    }

    /**
     * All the backups for the time line. A server which does not send "timeline" yet (older version, not restarted)
     * sends only "history" (20 newest, label "ID 12"): use it.
     */
    getTimeline(backup) {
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

    enrichHistoryForChart(history) {
        if (!history || history.length === 0) {
            return [];
        }
        const colors = {
            COMPLETED: {bg: 'rgba(36, 161, 72, 0.5)', border: 'rgba(36, 161, 72, 1)'},
            PARTIALBACKUP: {bg: 'rgba(218, 30, 218, 0.45)', border: 'rgba(218, 30, 218, 1)'},
            IN_PROGRESS: {bg: 'rgba(15, 98, 254, 0.45)', border: 'rgba(15, 98, 254, 1)'},
            FAILED: {bg: 'rgba(218, 30, 30, 0.45)', border: 'rgba(218, 30, 30, 1)'},
            UNKNOWN: {bg: 'rgba(141, 141, 141, 0.45)', border: 'rgba(141, 141, 141, 1)'},
        };
        return history.map((point) => {
            const palette = colors[point.status] || colors.UNKNOWN;
            return {
                ...point,
                backgroundColor: palette.bg,
                borderColor: palette.border
            };
        });
    }

    renderConnection(name, connectionInfo) {
        if (connectionInfo == null) {
            return <div>{name}</div>
        }
        return <div>
            <table>
                <tr>
                    <td>{name}&nbsp;</td>
                    <td>{connectionInfo?.explanation &&
                        <OverlayTrigger
                            placement="top"
                            overlay={<Tooltip
                                id="tooltip">{connectionInfo.explanation}</Tooltip>}>
                                                      <span className="d-inline-block">
                                                        <Terminal size={20} className="text-muted"/>
                                                      </span>
                        </OverlayTrigger>}
                    </td>
                </tr>
                <tr>
                    <td colSpan="2">
                        {this.renderConnectionTag(connectionInfo.connection)}</td>
                </tr>
            </table>
        </div>
    }

}

export default Dashboard;
