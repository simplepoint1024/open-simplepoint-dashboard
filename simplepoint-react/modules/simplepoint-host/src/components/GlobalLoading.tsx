import React from 'react';
import {Spin} from 'antd';

interface Props {
    visible: boolean;
    text?: string;
}

export const GlobalLoading: React.FC<Props> = ({visible, text}) => {
    if (!visible) return null;

    return (
        <div className="sp-bootstrap-loading" role="status">
            <div style={{display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 12}}>
                <Spin size="large" />
                {text}
            </div>
        </div>
    );
};
