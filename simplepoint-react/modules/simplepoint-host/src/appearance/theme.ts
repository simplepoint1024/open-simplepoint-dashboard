import {theme, type ThemeConfig} from 'antd';
import type {AppearancePreset, ResolvedMode} from './model';
import {classicPalette, materialPalette} from './palette.ts';

const tableDensity = {
  cellFontSize: 13, cellPaddingBlock: 10, cellPaddingInline: 12,
  cellPaddingBlockSM: 6, cellPaddingInlineSM: 8, headerBorderRadius: 0,
};

export function createAppearanceTheme(preset: AppearancePreset, mode: ResolvedMode): ThemeConfig {
  const algorithm = mode === 'dark' ? theme.darkAlgorithm : theme.defaultAlgorithm;
  if (preset === 'classic') {
    const c = classicPalette[mode];
    const isDark = mode === 'dark';
    return {
      algorithm,
      token: {
        colorPrimary: c.primary,
        colorPrimaryHover: c.primaryHover,
        colorPrimaryActive: c.primaryActive,
        colorPrimaryBg: c.selected,
        colorLink: c.primary,
        colorLinkHover: c.primaryHover,
        colorBgBase: c.surface,
        colorBgLayout: c.workspace,
        colorBgContainer: c.surface,
        colorBgElevated: c.surfaceElevated,
        colorText: c.onSurface,
        colorTextHeading: c.onSurface,
        colorTextSecondary: c.onSurfaceVariant,
        colorBorder: c.border,
        colorBorderSecondary: c.outlineVariant,
        colorSplit: c.outlineVariant,
        borderRadius: 6,
        borderRadiusSM: 4,
        borderRadiusLG: 10,
        fontWeightStrong: 600,
        fontFamily: "'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Noto Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif",
        boxShadow: isDark
          ? '0 8px 24px rgba(0, 0, 0, 0.45), 0 2px 6px rgba(0, 0, 0, 0.35)'
          : '0 6px 20px rgba(15, 23, 42, 0.08), 0 2px 6px rgba(15, 23, 42, 0.04)',
        boxShadowSecondary: isDark
          ? '0 4px 14px rgba(0, 0, 0, 0.38), 0 1px 4px rgba(0, 0, 0, 0.28)'
          : '0 2px 8px rgba(15, 23, 42, 0.06), 0 1px 2px rgba(15, 23, 42, 0.04)',
      },
      components: {
        Layout: {bodyBg: c.workspace, headerBg: c.surface, siderBg: c.surface, footerBg: c.workspace},
        Menu: {
          itemBorderRadius: 8,
          subMenuItemBorderRadius: 8,
          itemMarginInline: 8,
          itemMarginBlock: 3,
          itemBg: 'transparent',
          darkItemBg: 'transparent',
          subMenuItemBg: 'transparent',
          darkSubMenuItemBg: 'transparent',
          itemColor: c.onSurfaceVariant,
          darkItemColor: c.onSurfaceVariant,
          itemSelectedBg: c.selected,
          darkItemSelectedBg: c.selected,
          itemSelectedColor: c.primary,
          darkItemSelectedColor: c.primaryHover,
          itemHoverBg: isDark ? 'rgba(148, 163, 184, 0.1)' : '#f1f5f9',
          darkItemHoverBg: 'rgba(148, 163, 184, 0.1)',
        },
        Button: {
          borderRadius: 6,
          fontWeight: 500,
          primaryShadow: 'none',
          defaultShadow: 'none',
          dangerShadow: 'none',
        },
        Input: {borderRadius: 6},
        Select: {borderRadius: 6, optionSelectedBg: c.selected},
        Card: {borderRadiusLG: 10, headerBg: 'transparent'},
        Modal: {borderRadiusLG: 12, titleFontSize: 17},
        Drawer: {colorBgElevated: c.surface},
        Tag: {borderRadiusSM: 6},
        Table: {
          ...tableDensity,
          headerBg: c.surfaceSubtle,
          headerColor: c.onSurfaceVariant,
          borderColor: c.outlineVariant,
          rowHoverBg: isDark ? 'rgba(59, 130, 246, 0.12)' : '#f1f5f9',
          rowSelectedBg: c.selected,
          rowSelectedHoverBg: isDark ? 'rgba(59, 130, 246, 0.22)' : '#dbeafe',
        },
      },
    };
  }

  const p = materialPalette[mode];
  return {
    // Ant's dark algorithm attenuates primary/error seeds. Material roles already have their dark tones.
    algorithm: seed => ({...algorithm(seed), colorPrimary: p.primary, colorInfo: p.primary, colorError: p.error}),
    token: {
      colorPrimary: p.primary, colorPrimaryHover: p.primaryHover, colorPrimaryActive: p.primaryPressed,
      colorPrimaryBg: p.selected, colorLink: p.primary, colorLinkHover: p.primaryHover, colorLinkActive: p.primaryPressed,
      colorBgBase: p.surface, colorBgLayout: p.workspace, colorBgContainer: p.surface, colorBgElevated: p.surfaceContainer,
      colorTextBase: p.onSurface, colorText: p.onSurface, colorTextHeading: p.onSurface,
      colorTextSecondary: p.onSurfaceVariant, colorTextPlaceholder: p.onSurfaceVariant,
      colorBorder: p.outlineVariant, colorBorderSecondary: p.outlineVariant, colorSplit: p.outlineVariant, colorError: p.error,
      colorInfo: p.primary, colorFillQuaternary: p.surfaceContainer,
      colorBgTextHover: p.surfaceContainer, colorBgTextActive: p.surfaceContainerHigh,
      fontFamily: "'Google Sans', 'Google Sans Text', Roboto, 'Noto Sans SC', 'Noto Sans CJK SC', 'PingFang SC', 'Microsoft YaHei', Arial, sans-serif",
      fontWeightStrong: 500,
      borderRadius: 8, borderRadiusSM: 6, borderRadiusLG: 16,
      boxShadow: p.elevation.dialog, boxShadowSecondary: p.elevation.raised, boxShadowTertiary: p.elevation.surface,
    },
    components: {
      Layout: {bodyBg: p.workspace, headerBg: p.workspace, siderBg: p.workspace, footerBg: p.workspace},
      Menu: {
        itemBorderRadius: 24, subMenuItemBorderRadius: 24, itemBg: 'transparent', darkItemBg: 'transparent',
        subMenuItemBg: 'transparent', darkSubMenuItemBg: 'transparent', popupBg: p.surfaceContainer, darkPopupBg: p.surfaceContainer,
        itemColor: p.onSurfaceVariant, darkItemColor: p.onSurfaceVariant, darkGroupTitleColor: p.onSurfaceVariant,
        itemSelectedBg: p.selected, darkItemSelectedBg: p.selected,
        itemSelectedColor: p.onSelected, darkItemSelectedColor: p.onSelected,
        itemHoverBg: p.surfaceContainer, darkItemHoverBg: p.surfaceContainer, darkItemHoverColor: p.onSurface,
      },
      Button: {
        borderRadius: 100, borderRadiusSM: 100, borderRadiusLG: 100, fontWeight: 500,
        primaryColor: p.onPrimary, dangerColor: p.onError, defaultColor: p.primary, defaultBorderColor: p.outlineVariant,
        defaultHoverColor: p.primary, defaultHoverBg: p.surfaceContainer, defaultHoverBorderColor: p.outline,
        defaultActiveColor: p.primaryPressed, defaultActiveBg: p.surfaceContainerHigh, defaultActiveBorderColor: p.outline,
        textHoverBg: p.surfaceContainer,
        primaryShadow: 'none', defaultShadow: 'none', dangerShadow: 'none',
      },
      Input: {
        borderRadius: 8, activeBorderColor: p.primary, hoverBorderColor: p.outline,
        activeShadow: `0 0 0 1px ${p.primary}`,
      },
      InputNumber: {
        borderRadius: 8, activeBorderColor: p.primary, hoverBorderColor: p.outline,
        activeShadow: `0 0 0 1px ${p.primary}`,
      },
      DatePicker: {
        borderRadius: 8, activeBorderColor: p.primary, hoverBorderColor: p.outline,
        activeShadow: `0 0 0 1px ${p.primary}`,
      },
      Select: {
        borderRadius: 8, hoverBorderColor: p.outline, activeBorderColor: p.primary, activeOutlineColor: p.primary, controlOutlineWidth: 1,
        optionActiveBg: p.surfaceContainerHigh, optionSelectedBg: p.selected, optionSelectedColor: p.onSelected, optionSelectedFontWeight: 500,
      },
      Form: {labelColor: p.onSurfaceVariant},
      Card: {borderRadiusLG: 16, headerBg: 'transparent'},
      Drawer: {colorBgElevated: p.surface},
      Tag: {borderRadiusSM: 8},
      Segmented: {borderRadius: 100, borderRadiusSM: 100, trackBg: p.surfaceContainer, itemSelectedBg: p.surface},
      Checkbox: {colorWhite: p.onPrimary},
      Radio: {colorWhite: p.onPrimary, buttonSolidCheckedColor: p.onPrimary},
      Table: {
        ...tableDensity, headerColor: p.onSurfaceVariant, headerBg: p.surface, borderColor: p.outlineVariant,
        headerSplitColor: 'transparent', headerSortActiveBg: p.surfaceContainer, headerSortHoverBg: p.surfaceContainer,
        fixedHeaderSortActiveBg: p.surfaceContainer, rowHoverBg: p.surfaceContainer, rowSelectedBg: p.selected, rowSelectedHoverBg: p.selected,
      },
      Pagination: {itemActiveBg: p.selected, itemActiveColor: p.onSelected, itemActiveColorHover: p.onSelected},
      Modal: {borderRadiusLG: 28, titleFontSize: 22, titleLineHeight: 1.28, headerBg: p.surfaceContainer, contentBg: p.surfaceContainer},
    },
  };
}
