// -----------------------------------------------------------
//
// ClusterParametersCard
//
// The card "Cluster parameters" of the dashboard: everything comes from the section "cluster" of /api/dashboard/all
//
// -----------------------------------------------------------

import React from 'react';
import {Tag} from "carbon-components-react";
import {Card} from 'react-bootstrap';
import {renderStatusTag} from "./StatusTag";

/**
 * @param cluster the section "cluster" of /api/dashboard/all
 */
function ClusterParametersCard({cluster}) {
    return (
        <Card>
            <Card.Header style={{backgroundColor: "rgba(0,0,0,.03)"}}>Cluster parameters</Card.Header>
            <Card.Body>
                <table style={{borderCollapse: "separate", borderSpacing: "10px"}}>
                    <tbody>
                    <tr>
                        <td style={{verticalAlign: "middle"}}>Zeebe exporters</td>
                        <td style={{textAlign: "center"}}>
                            {renderStatusTag(cluster.statusCluster)}
                            <br/>
                            <span className="text-muted">{cluster.statusLabel}</span>
                        </td>
                    </tr>
                    <tr>
                        <td>Zeebe version</td>
                        <td style={{textAlign: "right"}}>{cluster.zeebeVersion || ""}</td>
                    </tr>
                    <tr>
                        <td>Cluster Size</td>
                        <td style={{textAlign: "right"}}>{cluster.clusterSize}</td>
                    </tr>
                    <tr>
                        <td>Partitions</td>
                        <td style={{textAlign: "right"}}>{cluster.partitionsCount}</td>
                    </tr>
                    <tr>
                        <td>Replication Factor</td>
                        <td style={{textAlign: "right"}}>{cluster.replicationfactor}</td>
                    </tr>
                    <tr>
                        <td>Cluster</td>
                        <td style={{textAlign: "right"}}>{cluster.clusterType || "Unknown"}</td>
                    </tr>
                    <tr>
                        <td>Secondary storage</td>
                        <td style={{textAlign: "right"}}>{cluster.secondaryStorage || "Unknown"}</td>
                    </tr>
                    <tr>
                        <td>Optimize</td>
                        <td style={{textAlign: "right"}}>
                            {cluster.optimize === "enabled"
                                ? <Tag type="green">enabled</Tag>
                                : <Tag type="gray">disabled</Tag>}
                        </td>
                    </tr>
                    </tbody>
                </table>
            </Card.Body>
        </Card>
    );
}

export default ClusterParametersCard;
