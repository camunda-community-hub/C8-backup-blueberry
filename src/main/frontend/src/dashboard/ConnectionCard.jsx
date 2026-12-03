// -----------------------------------------------------------
//
// ConnectionCard
//
// The card "Connection" of the dashboard: the connection to each component
//
// -----------------------------------------------------------

import React from 'react';
import {Card} from 'react-bootstrap';
import OverlayTrigger from "react-bootstrap/OverlayTrigger";
import Tooltip from "react-bootstrap/Tooltip";
import {Terminal} from "react-bootstrap-icons";
import {renderStatusTag} from "./StatusTag";

function renderConnection(name, connectionInfo) {
    if (connectionInfo == null) {
        return <div>{name}</div>
    }
    return <div>
        <table>
            <tbody>
            <tr>
                <td>{name}&nbsp;</td>
                <td>{connectionInfo?.explanation &&
                    <OverlayTrigger
                        placement="top"
                        overlay={<Tooltip id="tooltip">{connectionInfo.explanation}</Tooltip>}>
                        <span className="d-inline-block">
                            <Terminal size={20} className="text-muted"/>
                        </span>
                    </OverlayTrigger>}
                </td>
            </tr>
            <tr>
                <td colSpan="2">{renderStatusTag(connectionInfo.connection)}</td>
            </tr>
            </tbody>
        </table>
    </div>
}

/**
 * @param connection           the answer of /api/dashboard/checkConnection
 * @param optimizeEnabled      Optimize is in the cluster
 * @param elasticsearchEnabled the Elasticsearch of Optimize is used
 */
function ConnectionCard({connection, optimizeEnabled, elasticsearchEnabled}) {
    return (
        <Card>
            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Connection</Card.Header>
            <Card.Body>
                <table style={{borderCollapse: "separate", borderSpacing: "10px", tableLayout: "fixed", width: "100%"}}>
                    <tbody>
                    <tr>
                        <td style={{textAlign: "center"}}>{renderConnection("Zeebe", connection?.zeebe)}</td>
                        <td style={{textAlign: "center"}}>{renderConnection("Zeebe Actuator", connection?.zeebeActuator)}</td>
                        <td style={{textAlign: "center"}}>{renderConnection("Secondary Storage", connection?.secondaryStorage)}</td>
                        <td style={{textAlign: "center"}}>{renderConnection("Cluster", connection?.cluster)}</td>
                        {optimizeEnabled &&
                            <td>{renderConnection("Optimize", connection?.optimize)}</td>}
                        {elasticsearchEnabled &&
                            <td>{renderConnection("ElasticSearch for Optimize", connection?.elasticsearch)}</td>}
                    </tr>
                    <tr>
                        <td colSpan="4">{connection?.status}</td>
                    </tr>
                    </tbody>
                </table>
            </Card.Body>
        </Card>
    );
}

export default ConnectionCard;
