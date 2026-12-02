// -----------------------------------------------------------
//
// Parameters
//
// List of all runners available
//
// -----------------------------------------------------------

import React from 'react';
import RestCallService from "../services/RestCallService";
import ControllerPage from "../component/ControllerPage";
import BackupListTable from "../component/BackupListTable";
import RepositoryTable from "../component/RepositoryTable";
import {renderOperationSteps} from "../component/OperationLogMessages";

import {Button, InlineNotification, Tag, TextInput, Dropdown} from "carbon-components-react";
import {ArrowRepeat, DatabaseUp, Gear} from "react-bootstrap-icons";
import {Card} from "react-bootstrap";

const items = [{ id: "EXPLICIT", text: "Explicit" }, { id: "NEXTID", text: "Next id" }, { id: "TIMEBACKUP", text: "Time backup (yyyyMMddHHmm, UTC)" },];

class Backup extends React.Component {

    constructor(_props) {
        super();

        this.state = {
            display: {loading: false},
            parameter: {backupId: '',  backupPolicy: "NEXTID" },
            policyChosenByUser: false,
            resultCall: {status: 200, error: "", message: "", component: ""},
            listBackups: [],
            listUrlsBackup: [],
            currentBackup: {statusBackup: ""},
            backupSteps: [],
            backupConfiguration: {mode: "", schedule: "", retentionWindow: ""},
            docsBackupUrl: ""

        };

    }

    componentDidMount() {
        this.refreshListBackups();
        this.loadBackupSteps();
        this.loadBackupConfiguration();
        this.monitorBackup();

        // Call the monitor every minute
        this.intervalConnectionId = setInterval(() => {
            this.monitorBackup();
        }, 60000);

    }

    // Cleanup to clear the interval when the component unmounts
    componentWillUnmount() {
        console.log("Backup: componentWillUnmount");
        clearInterval(this.intervalConnectionId);
    }


    /*           {JSON.stringify(this.state.runners, null, 2) } */
    render() {
        const selectedPolicyItem = this.availableItems().find(
            (item) => item.id === this.effectivePolicy()
        );
        return (
            <div className={"container"}>
                <div className="row" style={{width: "100%"}}>
                    <div className="col-md-10">
                        <h1 className="title"><DatabaseUp/> Backup</h1>
                        <p className="text-muted" style={{fontSize: "0.85rem"}}>
                            Latest documentation:{" "}
                            <a href="https://docs.camunda.io/docs/self-managed/operational-guides/backup-restore/backup-and-restore/" target="_blank" rel="noreferrer">Backup and restore</a>
                            {" · "}
                            <a href="https://docs.camunda.io/docs/self-managed/operational-guides/backup-restore/elasticsearch/es-backup/" target="_blank" rel="noreferrer">Backup with Elasticsearch</a>
                        </p>
                        <InlineNotification kind="info" hideCloseButton="true" lowContrast="false">
                            Last backup are listed.
                        </InlineNotification>

                    </div>
                </div>

                <div className="row" style={{width: "100%"}}>
                    <div className="col-md-12">
                        <ControllerPage
                            error={this.state.resultCall.error}
                            errorMessage={this.state.resultCall.errorMessage}
                            loading={this.state.display.loading}/>
                    </div>
                </div>


                <div className="row" style={{marginTop: "10px"}}>
                    <div className="col-md-6">
                        <Card>
                            <Card.Header
                                style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>Backup</Card.Header>
                            <Card.Body>

                                <Dropdown
                                    id="backup-type-dropdown"
                                    label="Select backup type"
                                    items={this.availableItems()}
                                    itemToString={(item) => (item ? item.text : "")}
                                    selectedItem={selectedPolicyItem}
                                    onChange={({ selectedItem }) =>
                                        this.setState((prevState) => ({
                                            // from now on the choice of the user is kept
                                            policyChosenByUser: true,
                                            parameter: {
                                                ...prevState.parameter,
                                                backupPolicy: selectedItem.id,
                                            },
                                        }))
                                    }
                                />

                                <TextInput
                                    className="m-3"
                                    id="explicitId"
                                    labelText="Explicit ID (number only)"
                                    disabled={this.effectivePolicy() !== 'EXPLICIT'}
                                    value={this.state.parameter.backupId}
                                    type="number"
                                    onChange={(event) => {
                                        var parameter = this.state.parameter;
                                        parameter.backupId = event.target.value;
                                        this.setState({"parameter": parameter})
                                    }}
                                    placeholder="Enter some text"
                                />

                                <Button className="btn btn-warning btn-sm"
                                        onClick={() => {
                                            this.startBackup()
                                        }}
                                        disabled={this.state.display.loading || (this.effectivePolicy() === "EXPLICIT" && this.state.parameter.backupId === "")}>
                                    Start a backup
                                </Button>
                            </Card.Body>
                        </Card>
                    </div>
                    <div className="col-md-6">
                        {this.renderConfigurationCard()}
                    </div>
                </div>

                <div className="row" style={{marginTop: "10px"}}>
                    <div className="col-md-12">
                        {this.renderCurrentBackupCard()}
                    </div>
                </div>

                <div className="row" style={{marginTop: "10px"}}>
                    <Button className="btn btn-success btn-sm"
                            onClick={() => {
                                this.refreshListBackups();
                                this.monitorBackup();
                                this.loadBackupSteps();
                                this.loadBackupConfiguration();
                            }}
                            disabled={this.state.display.loading}>
                        <ArrowRepeat/> Refresh
                    </Button>
                </div>



                <InlineNotification kind="info" hideCloseButton="true" lowContrast="false"
                                    style={{marginTop: "12px"}}>
                    A backup is complete when every active component reports the same ID.
                    Missing components appear in the Missing column.
                    Optimize is omitted when its actuator URL is empty.
                    Restore stays disabled for a partial backup.
                </InlineNotification>

                <BackupListTable rows={this.state.listBackups}/>

                <div className="row" style={{marginTop: "10px"}}>
                    <div className="col-md-12">
                        <Card>
                            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>
                                List URLs
                            </Card.Header>
                            <Card.Body>
                                <table className="table is-hoverable is-fullwidth">
                                    <thead>
                                    <tr>
                                        <th>Component</th>
                                        <th>Url</th>
                                    </tr>
                                    </thead>
                                    <tbody>
                                    {this.state.listUrlsBackup ? this.state.listUrlsBackup.map((content, _index) =>
                                        <tr>
                                            <td>{content.name}</td>
                                            <td>{content.url}</td>
                                        </tr>
                                    ) : <div/>
                                    }
                                    </tbody>
                                </table>
                            </Card.Body>
                        </Card>
                    </div>
                </div>

                {this.state.backupSteps.length > 0 &&
                    <Card style={{marginTop: "16px"}}>
                        <Card.Header>Backup steps</Card.Header>
                        <Card.Body>
                            <ul style={{listStyle: "none", paddingLeft: 0}}>
                                {this.state.backupSteps.map((step) =>
                                    <li key={step.number}>&bull; {step.name}</li>)}
                            </ul>
                            {this.state.docsBackupUrl &&
                                <p className="text-muted" style={{marginTop: "8px", marginBottom: 0}}>
                                    <a href={this.state.docsBackupUrl} target="_blank" rel="noreferrer">Official backup guide</a>
                                </p>}
                        </Card.Body>
                    </Card>}
            </div>

        )
    }


    /**
     * The backup configuration of the cluster: mode, scheduler and retention period
     */
    renderConfigurationCard() {
        const config = this.state.backupConfiguration;
        const origin = (value) => value ? <Tag type={value === "ACTUATOR" ? "green" : "gray"} size="sm">
            {value === "ACTUATOR" ? "cluster" : "configuration"}</Tag> : null;
        return (
            <Card>
                <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>
                    <Gear/> Configuration
                </Card.Header>
                <Card.Body>
                    <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                        <tbody>
                        <tr>
                            <td>Backup mode</td>
                            <td>{config.mode ? <strong>{config.mode}</strong> : "—"} {origin(config.modeOrigin)}</td>
                        </tr>
                        <tr>
                            <td>Scheduler</td>
                            <td>{config.schedule ? <strong>{config.schedule}</strong> : ""} {origin(config.scheduleOrigin)}</td>
                        </tr>
                        <tr>
                            <td>Backup retention period</td>
                            <td>{config.retentionWindow ? <strong>{config.retentionWindow}</strong> : ""} {origin(config.retentionWindowOrigin)}</td>
                        </tr>
                        </tbody>
                    </table>
                    <p className="text-muted" style={{marginBottom: 0}}>
                        Read in the environment of Zeebe (CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS, _SCHEDULE,
                        _RETENTION_WINDOW), else in the configuration of Blueberry.
                    </p>
                </Card.Body>
            </Card>
        );
    }

    /**
     * The backup mode of the cluster is CONTINUOUS: Zeebe takes its backups itself, and the explicit id and the time backup are refused
     */
    isContinuous() {
        return this.state.backupConfiguration.mode === "CONTINUOUS";
    }

    /**
     * The types of backup the user can choose: in CONTINUOUS mode, neither "Explicit" nor "Time backup"
     */
    availableItems() {
        return this.isContinuous() ? items.filter((item) => item.id !== "EXPLICIT" && item.id !== "TIMEBACKUP") : items;
    }

    /**
     * The type of backup used: the one chosen, or "Next id" when the chosen one is not available in the mode of the cluster
     */
    effectivePolicy() {
        const policy = this.state.parameter.backupPolicy;
        return this.availableItems().some((item) => item.id === policy) ? policy : "NEXTID";
    }

    loadBackupConfiguration() {
        RestCallService.getInstance().getJson('blueberry/api/backup/parameter?', this, (httpPayload) => {
            if (!httpPayload.isError()) {
                this.setState({backupConfiguration: httpPayload.getData()});
            }
        });
    }

    renderCurrentBackupCard() {
        const cb = this.state.currentBackup;
        return (
            <Card>
                <Card.Header className="d-flex justify-content-between align-items-center"
                             style={{backgroundColor: "rgba(0,0,0,.03)", height: "50px"}}>
                    <span>Current backup</span>
                    <Button className="btn btn-sm btn-outline-secondary" title="Refresh" aria-label="Refresh"
                            onClick={() => this.monitorBackup()}>
                        <ArrowRepeat/>
                    </Button>
                </Card.Header>
                <Card.Body>
                    <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                        <tbody>
                        <tr>
                            <td style={{verticalAlign: "middle"}}>Status</td>
                            <td style={{textAlign: "center"}}>
                                {this.renderConnectionTag(cb.statusBackup)}
                            </td>
                        </tr>
                        <tr>
                            <td>Backup Id</td>
                            <td>{cb.backupId != null ? cb.backupId : "—"}</td>
                        </tr>
                        <tr>
                            <td>Advancement</td>
                            <td>{cb.step != null ? cb.step : "—"} / {cb.totalSteps != null ? cb.totalSteps : "—"}</td>
                        </tr>
                        <tr>
                            <td>Current operation</td>
                            <td>{cb.stepName || "—"}</td>
                        </tr>
                        <tr>
                            <td>Date status</td>
                            <td>{cb.dateStatus || "—"}</td>
                        </tr>
                        <tr>
                            <td style={{verticalAlign: "top"}}>Repository</td>
                            <td><RepositoryTable/></td>
                        </tr>
                        </tbody>
                    </table>
                    {renderOperationSteps(this.state.backupSteps, cb.messages,
                        ["COMPLETED", "TERMINATED", "FAILED"].includes(cb.statusBackup))}
                </Card.Body>
            </Card>
        );
    }

    loadBackupSteps() {
        RestCallService.getInstance().getJson('blueberry/api/backup/steps?', this, (httpPayload) => {
            if (!httpPayload.isError()) {
                const data = httpPayload.getData();
                this.setState({
                    backupSteps: data.steps || [],
                    docsBackupUrl: data.docsBackupUrl || ""
                });
            }
        });
    }

    renderConnectionTag(status, complete) {
        if (status === "PARTIALBACKUP" || (status === "COMPLETED" && complete === false)) {
            return <Tag type="magenta">Partial</Tag>;
        }
        if (!status)
            return <Tag type="gray">Unknown</Tag>;

        switch (status) {
            case "COMPLETED":
                return <Tag type="green">Complete</Tag>;
            case "FAILED":
                return <Tag type="red">Failed</Tag>;
            case "INPROGRESS":
                return <Tag type="blue">In progress</Tag>;
            case "READY":
                return <Tag type="green">Ready</Tag>;
            default:
                return <Tag type="gray">Unknown</Tag>;

        }
    }

    /* Set the display property
 * @param propertyName name of the property
 * @param propertyValue the value
 */
    setDisplayProperty(propertyName, propertyValue) {
        let displayObject = this.state.display;
        displayObject[propertyName] = propertyValue;
        this.setState({display: displayObject});
    }

    monitorBackup() {
        const tz = new Date().getTimezoneOffset();
        let uri = '/blueberry/api/backup/monitor?timezoneoffset=' + tz + '&';
        console.log("backup.monitorBackup http[" + uri + "]");

        var restCallService = RestCallService.getInstance();
        restCallService.getJson(uri, this, this.monitorBackupCallback);
    }

    monitorBackupCallback(httpPayload) {
        console.log("Backup.monitorBackupCallback");
        if (httpPayload.isError()) {
            console.log("Backup.monitorBackupCallback: error " + httpPayload.getError());
            this.setState({
                error: {status: 500, error: httpPayload.getError()},
                statusOperation: ""
            });
        } else {
            this.setState({currentBackup: httpPayload.getData()})
        }
    }


    refreshListBackups() {
        let uri = '/blueberry/api/backup/list?';
        console.log("backup.refresh http[" + uri + "]");

        this.setDisplayProperty("loading", true);
        this.setState({status: ""});
        var restCallService = RestCallService.getInstance();
        restCallService.getJson(uri, this, this.refreshListBackupsCallback);
    }

    refreshListBackupsCallback(httpPayload) {
        this.setDisplayProperty("loading", false);
        if (httpPayload.isError()) {
            console.log("Backup.monitorBackupCallback: error " + httpPayload.getError());
            this.setState({statusOperation: "Error"});
        } else {
            this.setState(
                {
                    resultCall: {
                        status: httpPayload.getData().status,
                        error: httpPayload.getData().error,
                        errorMessage: httpPayload.getData().errorMessage,
                        message: httpPayload.getData().message
                    },
                    listBackups: httpPayload.getData().listBackups,
                    listUrlsBackup: httpPayload.getData().listUrlsBackup
                })
            // The default type of backup follows the last backup, until the user chooses one
            const backups = httpPayload.getData().listBackups;
            this.setState((previous) => previous.policyChosenByUser ? null : {
                parameter: {...previous.parameter, backupPolicy: this.defaultBackupPolicy(backups)}
            });
        }
    }

    /**
     * The default type of backup: "Time backup" when the last backup id looks like a date (yyyyMMddHHmm, for example
     * 202611240020), else "Next id"
     */
    defaultBackupPolicy(backups) {
        let lastId = null;
        (backups || []).forEach((backup) => {
            const id = Number(backup.backupId);
            if (!isNaN(id) && (lastId === null || id > lastId)) {
                lastId = id;
            }
        });
        const looksLikeDate = lastId !== null
            && /^20\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])([01]\d|2[0-3])[0-5]\d$/.test(String(lastId));
        return looksLikeDate ? "TIMEBACKUP" : "NEXTID";
    }


    startBackup() {
        let uri = '/blueberry/api/backup/start?';
        console.log("backup.startBackup http[" + uri + "]");
        const explicitId = this.effectivePolicy() === "EXPLICIT" && this.state.parameter.backupId !== "" ? Number(this.state.parameter.backupId) : null;
        var parameterBackup = {"backupPolicy": this.effectivePolicy(), "backupId": explicitId}
        this.setDisplayProperty("loading", true);
        this.setState({status: ""});
        var restCallService = RestCallService.getInstance();
        restCallService.postJson(uri, parameterBackup, this, this.startBackupCallback);
    }

    startBackupCallback(httpPayload) {
        this.setDisplayProperty("loading", false);
        if (httpPayload.isError()) {
            debugger;
            console.log("Backup.startBackupCallback: error " + httpPayload.getError());
            this.setState({statusOperation: "Error"});
        } else {
            this.setState(
                {
                    resultCall: {
                        status: httpPayload.getData().status,
                        error: httpPayload.getData().error,
                        message: httpPayload.getData().message,
                        component: httpPayload.getData().component
                    },
                    backup: httpPayload.getData().backupId,
                    statusOperation: httpPayload.getData().statusOperation
                });
            this.monitorBackup();
            this.refreshListBackups();
        }
    }


}

export default Backup;