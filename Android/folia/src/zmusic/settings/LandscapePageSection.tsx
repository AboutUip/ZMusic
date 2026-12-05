import React, { useId } from 'react';
import { useTranslation } from 'react-i18next';
import { PanelsTopLeft } from 'lucide-react';
import { Toggle } from '../../components/modal/settings/kit';

// src/zmusic/settings/LandscapePageSection.tsx
// 抽屉的「播放页」分类：原来那个 360px 面板里除了外观之外仅有的两项——打开队列拼贴墙、
// 播放页透明背景。外观三行（场景 / 歌词样式 / 背景）已经升成抽屉自己的分类，这里只剩这两件。

type LandscapePageSectionProps = {
    transparentPlayerBackground: boolean;
    onToggleTransparentPlayerBackground: (enabled: boolean) => void;
    onOpenLattice: () => void;
};

const LandscapePageSection: React.FC<LandscapePageSectionProps> = ({
    transparentPlayerBackground,
    onToggleTransparentPlayerBackground,
    onOpenLattice,
}) => {
    const { t } = useTranslation();
    const transparentLabelId = useId();

    return (
        <div className="zl-embedded">
            <div className="zl-embedded-scroll st-scroll px-4 pt-2">
                <button
                    type="button"
                    onClick={onOpenLattice}
                    className="st-t-fast flex min-h-14 w-full items-center gap-3 rounded-xl px-3 text-left text-sm transition-colors active:bg-[var(--st-fill)]"
                >
                    <PanelsTopLeft size={18} />
                    <span className="min-w-0 flex-1">{t('home.lattice')}</span>
                </button>
                <div className="flex min-h-14 items-center gap-3 px-3">
                    <span id={transparentLabelId} className="min-w-0 flex-1 text-sm leading-5">
                        {t('options.transparentPlayerBackground')}
                    </span>
                    <Toggle
                        checked={transparentPlayerBackground}
                        onChange={onToggleTransparentPlayerBackground}
                        labelledBy={transparentLabelId}
                    />
                </div>
            </div>
        </div>
    );
};

export default LandscapePageSection;
