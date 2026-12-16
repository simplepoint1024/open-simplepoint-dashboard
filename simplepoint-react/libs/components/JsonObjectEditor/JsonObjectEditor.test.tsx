import {waitFor} from '@testing-library/react';
import {afterEach, describe, expect, it, vi} from 'vitest';
import {renderWithPlatform} from '../__tests__/testUtils';
import JsonObjectEditor from './index';
import {parseJsonObject} from './model';

describe('parseJsonObject', () => {
  it('parses valid JSON objects', () => {
    expect(parseJsonObject('{"env":"prod","retries":3}')).toEqual({env: 'prod', retries: 3});
    expect(parseJsonObject('{}')).toEqual({});
  });

  it('rejects non-object JSON values and malformed JSON syntax', () => {
    expect(() => parseJsonObject('[]')).toThrow('JSON 必须是一个对象');
    expect(() => parseJsonObject('null')).toThrow('JSON 必须是一个对象');
    expect(() => parseJsonObject('"text"')).toThrow('JSON 必须是一个对象');
    expect(() => parseJsonObject('42')).toThrow('JSON 必须是一个对象');
    expect(() => parseJsonObject('{invalid')).toThrow(SyntaxError);
  });
});

describe('JsonObjectEditor', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('renders valid JSON in CodeMirror and produces no lint error markers', async () => {
    const validate = vi.fn(parseJsonObject);
    const {container} = renderWithPlatform(
      <JsonObjectEditor value={'{"key": "value"}'} onChange={vi.fn()} validate={validate} />,
    );

    const content = container.querySelector('.cm-content');
    expect(content).toBeInTheDocument();
    expect(content).toHaveTextContent('{"key": "value"}');
    expect(content).toHaveAttribute('contenteditable', 'true');

    await waitFor(
      () => {
        expect(validate).toHaveBeenCalledWith('{"key": "value"}');
      },
      {timeout: 1500},
    );
    expect(container.querySelector('.cm-lintRange-error')).not.toBeInTheDocument();
  });

  it('surfaces lint error markers for invalid JSON and supports custom domain validators', async () => {
    const {container, rerender} = renderWithPlatform(
      <JsonObjectEditor value="[1, 2, 3]" onChange={vi.fn()} />,
    );

    await waitFor(
      () => {
        expect(container.querySelector('.cm-lintRange-error')).toBeInTheDocument();
      },
      {timeout: 1500},
    );

    // Updating to a valid JSON object clears lint error diagnostics
    rerender(<JsonObjectEditor value='{"ok": true}' onChange={vi.fn()} />);

    await waitFor(
      () => {
        expect(container.querySelector('.cm-lintRange-error')).not.toBeInTheDocument();
      },
      {timeout: 1500},
    );

    // Custom validator rejecting an otherwise valid JSON object marks lint error
    const customValidate = vi.fn((text: string) => {
      const parsed = parseJsonObject(text);
      if (!('requiredField' in parsed)) {
        throw new Error('缺少必填字段 requiredField');
      }
      return parsed;
    });

    rerender(<JsonObjectEditor value='{"ok": true}' onChange={vi.fn()} validate={customValidate} />);

    await waitFor(
      () => {
        expect(customValidate).toHaveBeenCalled();
        expect(container.querySelector('.cm-lintRange-error')).toBeInTheDocument();
      },
      {timeout: 1500},
    );
  });

  it('disables editing in read-only mode when disabled is true', () => {
    const {container} = renderWithPlatform(
      <JsonObjectEditor value='{"readonly": true}' onChange={vi.fn()} disabled />,
    );

    const content = container.querySelector('.cm-content');
    expect(content).toBeInTheDocument();
    expect(content).toHaveAttribute('contenteditable', 'false');
    expect(content).toHaveTextContent('{"readonly": true}');
  });
});
