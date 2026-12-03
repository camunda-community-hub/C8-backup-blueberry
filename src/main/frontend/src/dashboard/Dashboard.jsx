// -----------------------------------------------------------
//
// Dashboard
//
// Manage the dashboard. Root component
//
// -----------------------------------------------------------

import React from 'react';

import {Button, InlineNotification} from "carbon-components-react";
import RestCallService from "../services/RestCallService";
import {renderBackupConfigurationCard} from "../component/BackupConfigurationCard";
import {ArrowRepeat, Speedometer2} from "react-bootstrap-icons";
import BackupTimelineCard from "./BackupTimelineCard";
import BackupCard from "./BackupCard";
import SchedulerCard from "./SchedulerCard";
import ClusterParametersCard from "./ClusterParametersCard";
import ConnectionCard from "./ConnectionCard";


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
                    statusLabel: "",
                    zeebeVersion: "",
                    clusterType: "",
                    secondaryStorage: "",
                    optimize: "disabled"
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
                    elasticsearch: "disabled",
                },
                scheduler: {
                    statusScheduler: "INACTIF",
                    cron: "",
                    next: "",
                    delay: ""
                }

            },
            // The card Configuration: the answer of /api/backup/parameter
            backupConfiguration: null,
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
        this.loadBackupConfiguration();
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
        const dashboard = this.state.dashboard;
        return (<div className="page-wrapper">

                <div className="row" style={{width: "100%"}}>
                    <div className="col-md-10">
                        <h1 className="title"><Speedometer2/> Dashboard</h1>
                        <InlineNotification kind="info" hideCloseButton="true" lowContrast="false">
                            Backup timeline uses the merged list from all components. Refresh loads live data;
                            the page also auto-refreshes every 2 minutes (connections every 60 seconds).
                        </InlineNotification>
                        {dashboard.backup.statusBackup === "INPROGRESS" &&
                            <InlineNotification kind="warning" hideCloseButton="true" lowContrast="false"
                                                style={{marginTop: "8px"}}>
                                Backup in progress
                                {dashboard.backup.inProgressBackupId != null &&
                                    <> (ID {dashboard.backup.inProgressBackupId})</>}
                                {dashboard.backup.step && <> — {dashboard.backup.step}</>}
                            </InlineNotification>}
                    </div>

                    <div className="col-md-2">
                        <Button className="btn btn-success btn-sm"
                                onClick={() => {
                                    this.loadBackupConfiguration();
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
                        <BackupTimelineCard backup={dashboard.backup}/>
                    </div>
                </div>

                <div className="row" style={{width: "100%", marginTop: "10px"}}>
                    <div className="col-md-4">
                        <BackupCard backup={dashboard.backup} scheduler={dashboard.scheduler}/>
                        <div style={{marginTop: "10px"}}>
                            <SchedulerCard scheduler={dashboard.scheduler}/>
                        </div>
                    </div>
                    <div className="col-md-4">
                        {renderBackupConfigurationCard(this.state.backupConfiguration, () => this.refreshBackupConfiguration())}
                    </div>
                    <div className="col-md-4">
                        <ClusterParametersCard cluster={dashboard.cluster}/>
                    </div>
                </div>

                <div className="row" style={{width: "100%", marginTop: "10px"}}>
                    <div className="col-md-12">
                        <ConnectionCard connection={this.state.connection}
                                        optimizeEnabled={dashboard.cluster.optimize === "enabled"}
                                        elasticsearchEnabled={dashboard.configuration.elasticsearch === "enabled"}/>
                    </div>
                </div>
            </div>
        )
    }


    loadBackupConfiguration() {
        RestCallService.getInstance().getJson('blueberry/api/backup/parameter?', this, (httpPayload) => {
            if (!httpPayload.isError()) {
                this.setState({backupConfiguration: httpPayload.getData()});
            }
        });
    }

    /**
     * Ask Blueberry to read the configuration of the cluster again (POST /api/dashboard/parameter/refresh), then show it
     */
    refreshBackupConfiguration() {
        RestCallService.getInstance().postJson('blueberry/api/dashboard/parameter/refresh?', {}, this, (httpPayload) => {
            if (!httpPayload.isError()) {
                this.setState({backupConfiguration: httpPayload.getData()});
            }
        });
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
}

export default Dashboard;
