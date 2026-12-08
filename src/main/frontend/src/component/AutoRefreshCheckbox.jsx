import React from "react";

/**
 * The checkbox "Automatic refresh", placed just after the Refresh button of a page: the page refreshes itself every minute while it is checked
 */
export default function AutoRefreshCheckbox({checked, onChange}) {
    return (
        <label style={{marginLeft: "12px", display: "inline-flex", alignItems: "center", gap: "6px", cursor: "pointer"}}>
            <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)}/>
            Automatic refresh (1 mn)
        </label>
    );
}
