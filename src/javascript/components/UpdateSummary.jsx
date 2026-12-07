import React from 'react';
import * as PropTypes from 'prop-types';
import {useTranslation} from 'react-i18next';
import {Button, Typography} from '@jahia/moonstone';
import {UPDATE_JUMPS} from '../utils/updateJump';
import styles from './ModuleManagementCommunityApp.scss';

/**
 * One line above the filters: how many installed modules have an update, how many of each kind, and when the
 * updates were checked. A kind of update is a button that shows its modules.
 * A server that checks nothing, in read-only mode or on a browsing node, answers no update and no time: the line
 * then says nothing, as no check found that every module is up to date.
 */
export const UpdateSummary = ({modules, lastUpdate, onShowJump}) => {
    const {t} = useTranslation('module-management-community');
    const withUpdate = modules.filter(module => module.available);
    const counts = UPDATE_JUMPS
        .map(jump => ({jump, count: withUpdate.filter(module => module.jump === jump).length}))
        .filter(({count}) => count > 0);

    if (withUpdate.length === 0 && !lastUpdate) {
        return null;
    }

    return (
        <div className={styles.updateSummary} data-testid="update-summary">
            <Typography variant="body" weight="bold" data-testid="update-summary-total">
                {withUpdate.length > 0 ? t('label.summary.available', {count: withUpdate.length}) : t('label.summary.none')}
            </Typography>
            {counts.map(({jump, count}) => (
                <Button key={jump}
                        variant="ghost"
                        size="small"
                        label={t('label.summary.jump', {jump: t(`label.updateJump.${jump}`), count, interpolation: {escapeValue: false}})}
                        aria-label={t('label.summary.showJump', {jump: t(`label.updateJump.${jump}`), count, interpolation: {escapeValue: false}})}
                        data-testid="update-summary-jump"
                        data-jump={jump}
                        onClick={() => onShowJump(jump)}/>
            ))}
            {lastUpdate && (
                <Typography variant="caption" className={styles.updateSummaryDate}>
                    {t('label.lastUpdate', {date: lastUpdate, interpolation: {escapeValue: false}})}
                </Typography>
            )}
        </div>
    );
};

UpdateSummary.propTypes = {
    modules: PropTypes.arrayOf(PropTypes.shape({
        available: PropTypes.string,
        jump: PropTypes.oneOf([...UPDATE_JUMPS, null])
    })).isRequired,
    lastUpdate: PropTypes.string,
    onShowJump: PropTypes.func.isRequired
};
