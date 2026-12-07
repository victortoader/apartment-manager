import React, { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { applicationContactFields as contact, applicationFields, applicationSections, constraints } from './vocabulary';

const API = process.env.REACT_APP_API_URL || '';

const SECTIONS = applicationSections.map(({ key }) => ({ key, labelKey: `application.section.${key}` }));

const FIELDS = applicationFields
  .filter((field) => field.onForm)
  .map(({ section, name, messageKey, type }) => ({ section, name, labelKey: `application.${messageKey}`, type }));

function ApplyModal({ apartment, onClose, onSuccess }) {
  const { t } = useTranslation();
  const [formValues, setFormValues] = useState({});
  const [files, setFiles] = useState([]);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState(false);
  const [openSections, setOpenSections] = useState({});

  const toggleSection = (key) => {
    setOpenSections(prev => ({ ...prev, [key]: !prev[key] }));
  };

  const handleChange = (name, value) => {
    setFormValues(prev => ({ ...prev, [name]: value }));
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (files.length === 0) {
      setError(t('application.requiredFile'));
      return;
    }
    const nonPdf = files.find(f => f.type !== 'application/pdf');
    if (nonPdf) {
      setError(t('application.pdfOnly'));
      return;
    }
    const valueOf = (role) => (formValues[contact[role]] || '').trim();
    const applicantName = [valueOf('firstName'), valueOf('lastName')].filter(Boolean).join(' ');
    if (!applicantName) {
      setError(t('application.requiredName'));
      return;
    }
    const applicantEmail = valueOf('email');
    if (!new RegExp(constraints.applicantEmail.pattern).test(applicantEmail)) {
      setError(t('application.invalidEmail'));
      return;
    }
    setUploading(true);
    setError('');
    const formData = new FormData();
    formData.append('apartmentId', apartment.id);
    formData.append('applicantName', applicantName);
    formData.append('applicantEmail', applicantEmail);
    formData.append('applicantPhone', valueOf('mobilePhone') || valueOf('privatePhone'));
    formData.append('formData', JSON.stringify(formValues));
    files.forEach(f => formData.append('files', f));
    try {
      const res = await fetch(`${API}/api/applications`, {
        method: 'POST',
        body: formData
      });
      if (res.ok) {
        setSuccess(true);
        setTimeout(() => { onSuccess(); }, 2000);
      } else {
        const data = await res.json();
        setError(data.error || t('presentationList.applyError'));
      }
    } catch {
      setError(t('presentationList.applyError'));
    }
    setUploading(false);
  };

  const fieldsBySection = {};
  FIELDS.forEach(f => {
    if (!fieldsBySection[f.section]) fieldsBySection[f.section] = [];
    fieldsBySection[f.section].push(f);
  });

  return (
    <div className="modal-overlay" onClick={onClose}>
      <div className="modal-box apply-modal-wide" onClick={e => e.stopPropagation()}>
        {success ? (
          <>
            <h3>{t('presentationList.applySuccess')}</h3>
            <p>{t('presentationList.applySuccessMsg')}</p>
          </>
        ) : (
          <>
            <h3>{t('presentationList.applyFor')} {apartment.title}</h3>
            <form className="apply-form-full" onSubmit={handleSubmit}>
              {error && <div className="login-error">{error}</div>}
              <div className="apply-sections">
                {SECTIONS.map(section => {
                  const fields = fieldsBySection[section.key] || [];
                  if (fields.length === 0) return null;
                  const isOpen = openSections[section.key] !== false;
                  return (
                    <div key={section.key} className="apply-section">
                      <div className="apply-section-header" onClick={() => toggleSection(section.key)}>
                        <span>{t(section.labelKey)}</span>
                        <span className="apply-section-arrow">{isOpen ? '▾' : '▸'}</span>
                      </div>
                      {isOpen && (
                        <div className="apply-section-body">
                          {fields.map(field => (
                            <div key={field.name} className="apply-field">
                              <label>{t(field.labelKey)}</label>
                              {field.type === 'textarea' ? (
                                <textarea value={formValues[field.name] || ''} onChange={e => handleChange(field.name, e.target.value)} rows={3} />
                              ) : field.type === 'checkbox' ? (
                                <div className="apply-checkbox-row">
                                  <input type="checkbox" checked={!!formValues[field.name]} onChange={e => handleChange(field.name, e.target.checked ? 'Ja' : '')} />
                                  <span>{t('application.yes')}</span>
                                </div>
                              ) : field.type === 'date' ? (
                                <input type="date" value={formValues[field.name] || ''} onChange={e => handleChange(field.name, e.target.value)} />
                              ) : (
                                <input type={field.type || 'text'} value={formValues[field.name] || ''} onChange={e => handleChange(field.name, e.target.value)} />
                              )}
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>

              <div className="apply-file-section">
                {files.length > 0 && (
                  <ul className="apply-file-list">
                    {files.map((f, i) => <li key={i}>{f.name}</li>)}
                  </ul>
                )}
                <label className="btn-upload large">
                  {files.length > 0 ? t('presentationList.addMoreFiles') : t('presentationList.chooseFile')}
                  <input type="file" hidden accept=".pdf" onChange={e => { const pdfs = Array.from(e.target.files).filter(f => f.type === 'application/pdf'); if (pdfs.length < e.target.files.length) { setError(t('application.pdfOnly')); } else { setError(''); } setFiles(prev => [...prev, ...pdfs]); }} />
                </label>
              </div>

              <div className="modal-actions">
                <button type="button" className="btn-cancel small" onClick={onClose}>{t('cancel')}</button>
                <button type="submit" className="btn-primary small" disabled={uploading}>
                  {uploading ? t('presentationList.submitting') : t('presentationList.submit')}
                </button>
              </div>
            </form>
          </>
        )}
      </div>
    </div>
  );
}

export default ApplyModal;
