import React, {useEffect, useRef} from 'react';
import * as PropTypes from 'prop-types';
import {useTranslation} from 'react-i18next';
import {Button, Modal, ModalBody, ModalFooter, ModalHeader, Typography} from '@jahia/moonstone';
import {focusFooterAction} from './dialogFocus';

const TITLE_ID = 'force-update-all-title';
const MESSAGE_ID = 'force-update-all-message';

/**
 * Asks root to confirm an update of all the modules above the update limit. The focus starts on Cancel.
 */
export const ForceUpdateAllDialog = ({isOpen, count, limit, isDryRun, onCancel, onConfirm}) => {
    const {t} = useTranslation('module-management-community');
    const footerRef = useRef(null);

    useEffect(() => {
        if (!isOpen) {
            return undefined;
        }

        // The focus manager of the Modal focuses its first button in a frame of its own: Cancel takes the focus a frame later
        const frame = requestAnimationFrame(() => focusFooterAction(footerRef, 'cancel'));
        return () => cancelAnimationFrame(frame);
    }, [isOpen]);

    return (
        <Modal isOpen={isOpen}
               size="medium"
               role="alertdialog"
               aria-labelledby={TITLE_ID}
               aria-describedby={MESSAGE_ID}
               data-testid="force-update-all-dialog"
               onOpenChange={open => !open && onCancel()}
        >
            <>
                <ModalHeader id={TITLE_ID} title={t('label.updateAllLimit.confirm.title', {count})}/>
                <ModalBody id={MESSAGE_ID}>
                    <Typography variant="body">
                        {t(isDryRun ? 'label.updateAllLimit.confirm.messageDry' : 'label.updateAllLimit.confirm.messageLive', {count, limit})}
                    </Typography>
                </ModalBody>
                <ModalFooter ref={footerRef}>
                    <Button variant="default"
                            size="big"
                            color="danger"
                            label={t('label.updateAllLimit.confirm.proceed', {count})}
                            data-focus="proceed"
                            data-testid="force-update-all-confirm"
                            onClick={onConfirm}/>
                    <Button variant="ghost"
                            size="big"
                            label={t('label.cancel')}
                            data-focus="cancel"
                            data-testid="force-update-all-cancel"
                            onClick={onCancel}/>
                </ModalFooter>
            </>
        </Modal>
    );
};

ForceUpdateAllDialog.propTypes = {
    isOpen: PropTypes.bool.isRequired,
    count: PropTypes.number.isRequired,
    limit: PropTypes.number.isRequired,
    isDryRun: PropTypes.bool.isRequired,
    onCancel: PropTypes.func.isRequired,
    onConfirm: PropTypes.func.isRequired
};
